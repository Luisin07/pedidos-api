package com.luisin.pedidos.domain;

import com.luisin.pedidos.exception.RegraDeNegocioException;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Entity
@Table(name = "pedidos")
public class Pedido {

    // ===== BLOCO 1: mapeamento_colunas =====
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "cliente_nome", nullable = false, length = 150)
    private String clienteNome;

    @Column(nullable = false, length = 8)
    private String cep;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private StatusPedido status;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal subtotal;

    @Column(name = "valor_frete", nullable = false, precision = 12, scale = 2)
    private BigDecimal valorFrete;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal total;

    @Column(name = "chave_idempotencia", nullable = false, unique = true, length = 100)
    private String chaveIdempotencia;

    @Column(name = "hash_requisicao", nullable = false, length = 64)
    private String hashRequisicao;

    @Column(name = "pedido_estoque_id")
    private Long pedidoEstoqueId;

    @Version
    @Column(nullable = false)
    private Long versao;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private OffsetDateTime criadoEm;

    @Column(name = "atualizado_em", nullable = false)
    private OffsetDateTime atualizadoEm;

    @OneToMany(mappedBy = "pedido", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ItemPedido> itens = new ArrayList<>();

    // ===== BLOCO 2: construtores (JPA exige o vazio protegido) =====
    protected Pedido() {
    }

    public Pedido(String clienteNome, String cep, String chaveIdempotencia, String hashRequisicao) {
        this.clienteNome = clienteNome;
        this.cep = cep;
        this.chaveIdempotencia = chaveIdempotencia;
        this.hashRequisicao = hashRequisicao;
        this.status = StatusPedido.PENDENTE;
        this.subtotal = BigDecimal.ZERO;
        this.valorFrete = BigDecimal.ZERO;
        this.total = BigDecimal.ZERO;
    }

    // ===== BLOCO 3: itens_e_totais (regra 1: total sempre no servidor) =====
    public void adicionarItem(ItemPedido item) {
        item.vincularAo(this);
        itens.add(item);
    }

    public void calcularTotais(BigDecimal valorFrete) {
        this.subtotal = itens.stream()
                .map(ItemPedido::getSubtotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        this.valorFrete = valorFrete;
        this.total = this.subtotal.add(valorFrete);
    }

    public void vincularPedidoEstoque(Long pedidoEstoqueId) {
        this.pedidoEstoqueId = pedidoEstoqueId;
    }

    // ===== BLOCO 4: mudancas_de_status (regras 3 e 4) =====
    public void alterarStatus(StatusPedido novo) {
        if (!status.podeMudarPara(novo)) {
            throw new RegraDeNegocioException("Transição de status inválida: " + status + " → " + novo);
        }
        this.status = novo;
    }

    public void garantirQuePodeCancelar() {
        if (status != StatusPedido.PENDENTE) {
            throw new RegraDeNegocioException("Pedido " + status + " não pode ser cancelado");
        }
    }

    public void cancelar() {
        garantirQuePodeCancelar();
        this.status = StatusPedido.CANCELADO;
    }

    // ===== BLOCO 5: datas_automaticas =====
    @PrePersist
    void aoCriar() {
        OffsetDateTime agora = OffsetDateTime.now().truncatedTo(ChronoUnit.MICROS);
        this.criadoEm = agora;
        this.atualizadoEm = agora;
    }

    @PreUpdate
    void aoAtualizar() {
        this.atualizadoEm = OffsetDateTime.now().truncatedTo(ChronoUnit.MICROS);
    }

    // ===== BLOCO 6: getters =====
    public Long getId() { return id; }
    public String getClienteNome() { return clienteNome; }
    public String getCep() { return cep; }
    public StatusPedido getStatus() { return status; }
    public BigDecimal getSubtotal() { return subtotal; }
    public BigDecimal getValorFrete() { return valorFrete; }
    public BigDecimal getTotal() { return total; }
    public String getChaveIdempotencia() { return chaveIdempotencia; }
    public String getHashRequisicao() { return hashRequisicao; }
    public Long getPedidoEstoqueId() { return pedidoEstoqueId; }
    public OffsetDateTime getCriadoEm() { return criadoEm; }
    public OffsetDateTime getAtualizadoEm() { return atualizadoEm; }
    public List<ItemPedido> getItens() { return Collections.unmodifiableList(itens); }
}