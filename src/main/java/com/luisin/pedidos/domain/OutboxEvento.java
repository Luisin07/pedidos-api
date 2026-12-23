package com.luisin.pedidos.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "outbox_eventos")
public class OutboxEvento {

    // ===== BLOCO 1: tipos_e_situacoes =====
    public enum Tipo {
        PEDIDO_CRIADO,
        PEDIDO_CANCELADO
    }

    public enum Status {
        PENDENTE,
        PUBLICADO
    }

    // ===== BLOCO 2: mapeamento_colunas =====
    @Id
    @Column(name = "event_id")
    private UUID eventId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private Tipo tipo;

    @Column(name = "pedido_id", nullable = false)
    private Long pedidoId;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;

    @Column(nullable = false)
    private Integer tentativas;

    @Column(name = "proxima_tentativa_em", nullable = false)
    private OffsetDateTime proximaTentativaEm;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private OffsetDateTime criadoEm;

    @Column(name = "publicado_em")
    private OffsetDateTime publicadoEm;

    // ===== BLOCO 3: construtores (todo evento nasce PENDENTE) =====
    protected OutboxEvento() {
    }

    public OutboxEvento(UUID eventId, Tipo tipo, Long pedidoId, String payload, OffsetDateTime criadoEm) {
        this.eventId = eventId;
        this.tipo = tipo;
        this.pedidoId = pedidoId;
        this.payload = payload;
        this.status = Status.PENDENTE;
        this.tentativas = 0;
        this.proximaTentativaEm = criadoEm;
        this.criadoEm = criadoEm;
    }

    // ===== BLOCO 4: getters =====
    public UUID getEventId() { return eventId; }
    public Tipo getTipo() { return tipo; }
    public Long getPedidoId() { return pedidoId; }
    public String getPayload() { return payload; }
    public Status getStatus() { return status; }
    public Integer getTentativas() { return tentativas; }
    public OffsetDateTime getProximaTentativaEm() { return proximaTentativaEm; }
    public OffsetDateTime getCriadoEm() { return criadoEm; }
    public OffsetDateTime getPublicadoEm() { return publicadoEm; }
}