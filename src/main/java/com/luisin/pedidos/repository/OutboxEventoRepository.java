package com.luisin.pedidos.repository;

import com.luisin.pedidos.domain.OutboxEvento;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

public interface OutboxEventoRepository extends JpaRepository<OutboxEvento, UUID> {

    // ===== BLOCO 1: busca_pendentes (mais antigos primeiro) =====
    @Query(nativeQuery = true, value = """
            SELECT *
              FROM outbox_eventos
             WHERE status = 'PENDENTE'
               AND proxima_tentativa_em <= now()
             ORDER BY criado_em
             LIMIT 50
            """)
    List<OutboxEvento> buscarPendentes();

    // ===== BLOCO 2: registra_resultado =====
    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = """
            UPDATE outbox_eventos
               SET status = 'PUBLICADO',
                   publicado_em = now()
             WHERE event_id = :eventId
            """)
    int marcarPublicado(@Param("eventId") UUID eventId);

    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = """
            UPDATE outbox_eventos
               SET tentativas = tentativas + 1,
                   proxima_tentativa_em = now() + :segundos * interval '1 second'
             WHERE event_id = :eventId
               AND status = 'PENDENTE'
            """)
    int registrarFalha(@Param("eventId") UUID eventId, @Param("segundos") long segundos);
}