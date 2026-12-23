package com.luisin.pedidos.repository;

import com.luisin.pedidos.domain.ReservaEstoque;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

public interface ReservaEstoqueRepository extends JpaRepository<ReservaEstoque, Long> {

    // ===== BLOCO 1: consulta_por_chave =====
    Optional<ReservaEstoque> findByChaveIdempotencia(String chaveIdempotencia);

    // ===== BLOCO 2: renova_e_confirma (só se ainda estiver ABERTA) =====
    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = """
            UPDATE reservas_estoque
               SET atualizado_em = now()
             WHERE chave_idempotencia = :chave
               AND status = 'ABERTA'
            """)
    int renovar(@Param("chave") String chave);

    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = """
            UPDATE reservas_estoque
               SET status = 'CONFIRMADA',
                   pedido_estoque_id = :pedidoEstoqueId,
                   atualizado_em = now()
             WHERE chave_idempotencia = :chave
               AND status = 'ABERTA'
            """)
    int confirmar(@Param("chave") String chave, @Param("pedidoEstoqueId") Long pedidoEstoqueId);

    // ===== BLOCO 3: compensacao (CONFIRMADA nunca é desfeita aqui) =====
    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = """
            UPDATE reservas_estoque
               SET status = 'COMPENSANDO',
                   pedido_estoque_id = :pedidoEstoqueId,
                   proxima_tentativa_em = now() + interval '10 seconds',
                   atualizado_em = now()
             WHERE chave_idempotencia = :chave
               AND status = 'ABERTA'
            """)
    int iniciarCompensacao(@Param("chave") String chave, @Param("pedidoEstoqueId") Long pedidoEstoqueId);

    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = """
            UPDATE reservas_estoque
               SET status = 'COMPENSADA',
                   pedido_estoque_id = :pedidoEstoqueId,
                   proxima_tentativa_em = NULL,
                   atualizado_em = now()
             WHERE chave_idempotencia = :chave
               AND status IN ('ABERTA', 'COMPENSANDO')
            """)
    int marcarCompensada(@Param("chave") String chave, @Param("pedidoEstoqueId") Long pedidoEstoqueId);

    // ===== BLOCO 4: reconciliador_encontra_e_toma (condição repetida no UPDATE) =====
    @Query(nativeQuery = true, value = """
            SELECT *
              FROM reservas_estoque
             WHERE (status = 'ABERTA' AND atualizado_em < now() - interval '60 seconds')
                OR (status = 'COMPENSANDO' AND proxima_tentativa_em <= now())
             ORDER BY atualizado_em
             LIMIT 50
            """)
    List<ReservaEstoque> buscarParadas();

    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = """
            UPDATE reservas_estoque
               SET status = 'COMPENSANDO',
                   proxima_tentativa_em = now() + interval '10 seconds',
                   atualizado_em = now()
             WHERE id = :id
               AND ((status = 'ABERTA' AND atualizado_em < now() - interval '60 seconds')
                 OR (status = 'COMPENSANDO' AND proxima_tentativa_em <= now()))
            """)
    int tomar(@Param("id") Long id);

    // ===== BLOCO 5: reconciliador_registra_resultado =====
    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = """
            UPDATE reservas_estoque
               SET pedido_estoque_id = :pedidoEstoqueId,
                   atualizado_em = now()
             WHERE id = :id
               AND status = 'COMPENSANDO'
            """)
    int vincularPedidoEstoque(@Param("id") Long id, @Param("pedidoEstoqueId") Long pedidoEstoqueId);

    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = """
            UPDATE reservas_estoque
               SET status = 'COMPENSADA',
                   proxima_tentativa_em = NULL,
                   atualizado_em = now()
             WHERE id = :id
               AND status = 'COMPENSANDO'
            """)
    int encerrar(@Param("id") Long id);

    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = """
            UPDATE reservas_estoque
               SET tentativas = tentativas + 1,
                   proxima_tentativa_em = now() + :segundos * interval '1 second',
                   ultimo_erro = :erro,
                   atualizado_em = now()
             WHERE id = :id
               AND status = 'COMPENSANDO'
            """)
    int registrarFalha(@Param("id") Long id, @Param("segundos") long segundos, @Param("erro") String erro);
}