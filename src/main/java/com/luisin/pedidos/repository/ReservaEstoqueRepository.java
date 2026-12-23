package com.luisin.pedidos.repository;

import com.luisin.pedidos.domain.ReservaEstoque;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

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
}