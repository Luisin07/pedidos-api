package com.luisin.pedidos.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;

@Entity
@Table(name = "reservas_estoque")
public class ReservaEstoque {

    // ===== BLOCO 1: situacoes_da_reserva =====
    public enum Status {
        ABERTA,
        CONFIRMADA,
        COMPENSANDO,
        COMPENSADA
    }

    // ===== BLOCO 2: mapeamento_colunas =====
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "chave_idempotencia", nullable = false, unique = true, length = 100)
    private String chaveIdempotencia;

    @Column(name = "hash_requisicao", nullable = false, length = 64)
    private String hashRequisicao;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String itens;

    @Column(name = "pedido_estoque_id")
    private Long pedidoEstoqueId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;

    @Column(nullable = false)
    private Integer tentativas;

    @Column(name = "proxima_tentativa_em")
    private OffsetDateTime proximaTentativaEm;

    @Column(name = "ultimo_erro", columnDefinition = "TEXT")
    private String ultimoErro;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private OffsetDateTime criadoEm;

    @Column(name = "atualizado_em", nullable = false)
    private OffsetDateTime atualizadoEm;

    // ===== BLOCO 3: construtores (toda reserva nasce ABERTA) =====
    protected ReservaEstoque() {
    }

    public ReservaEstoque(String chaveIdempotencia, String hashRequisicao, String itens) {
        OffsetDateTime agora = OffsetDateTime.now().truncatedTo(ChronoUnit.MICROS);
        this.chaveIdempotencia = chaveIdempotencia;
        this.hashRequisicao = hashRequisicao;
        this.itens = itens;
        this.status = Status.ABERTA;
        this.tentativas = 0;
        this.criadoEm = agora;
        this.atualizadoEm = agora;
    }

    // ===== BLOCO 4: getters =====
    public Long getId() { return id; }
    public String getChaveIdempotencia() { return chaveIdempotencia; }
    public String getHashRequisicao() { return hashRequisicao; }
    public String getItens() { return itens; }
    public Long getPedidoEstoqueId() { return pedidoEstoqueId; }
    public Status getStatus() { return status; }
    public Integer getTentativas() { return tentativas; }
    public OffsetDateTime getProximaTentativaEm() { return proximaTentativaEm; }
    public String getUltimoErro() { return ultimoErro; }
    public OffsetDateTime getCriadoEm() { return criadoEm; }
    public OffsetDateTime getAtualizadoEm() { return atualizadoEm; }
}