package com.luisin.pedidos.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;

@Entity
@Table(name = "itens_pedido")
public class ItemPedido {

    // ===== BLOCO 1: mapeamento_colunas =====
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "pedido_id", nullable = false)
    private Pedido pedido;

    @Column(name = "variacao_id", nullable = false)
    private Long variacaoId;

    @Column(name = "sku_variacao", length = 100)
    private String skuVariacao;

    @Column(nullable = false)
    private Integer quantidade;

    @Column(name = "preco_unitario", nullable = false, precision = 12, scale = 2)
    private BigDecimal precoUnitario;

    // ===== BLOCO 2: construtores (preço vem do Laravel, nunca do cliente) =====
    protected ItemPedido() {
    }

    public ItemPedido(Long variacaoId, String skuVariacao, Integer quantidade, BigDecimal precoUnitario) {
        this.variacaoId = variacaoId;
        this.skuVariacao = skuVariacao;
        this.quantidade = quantidade;
        this.precoUnitario = precoUnitario;
    }

    // ===== BLOCO 3: vinculo_e_subtotal =====
    void vincularAo(Pedido pedido) {
        this.pedido = pedido;
    }

    public BigDecimal getSubtotal() {
        return precoUnitario.multiply(BigDecimal.valueOf(quantidade));
    }

    // ===== BLOCO 4: getters =====
    public Long getId() { return id; }
    public Long getVariacaoId() { return variacaoId; }
    public String getSkuVariacao() { return skuVariacao; }
    public Integer getQuantidade() { return quantidade; }
    public BigDecimal getPrecoUnitario() { return precoUnitario; }
}