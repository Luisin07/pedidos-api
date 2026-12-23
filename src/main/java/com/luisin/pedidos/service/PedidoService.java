package com.luisin.pedidos.service;

import com.luisin.pedidos.client.EstoqueFreteClient;
import com.luisin.pedidos.client.EstoqueFreteClient.ItemEstoque;
import com.luisin.pedidos.client.EstoqueFreteClient.PedidoEstoque;
import com.luisin.pedidos.domain.ItemPedido;
import com.luisin.pedidos.domain.OutboxEvento;
import com.luisin.pedidos.domain.Pedido;
import com.luisin.pedidos.domain.ReservaEstoque;
import com.luisin.pedidos.domain.StatusPedido;
import com.luisin.pedidos.dto.CriarPedidoRequest;
import com.luisin.pedidos.dto.PedidoResponse;
import com.luisin.pedidos.dto.PedidoResumoResponse;
import com.luisin.pedidos.exception.ApiException;
import com.luisin.pedidos.repository.PedidoRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class PedidoService {

    // ===== BLOCO 1: dependencias =====
    private static final int TAMANHO_MAXIMO_CHAVE = 100;

    private final PedidoRepository repository;
    private final EstoqueFreteClient estoque;
    private final TransactionTemplate transacao;
    private final ReservaEstoqueService reservas;
    private final OutboxService outbox;

    public PedidoService(PedidoRepository repository, EstoqueFreteClient estoque, TransactionTemplate transacao,
                         ReservaEstoqueService reservas, OutboxService outbox) {
        this.repository = repository;
        this.estoque = estoque;
        this.transacao = transacao;
        this.reservas = reservas;
        this.outbox = outbox;
    }

    public record Resultado(PedidoResponse pedido, boolean criado) {
    }

    // ===== BLOCO 2: cria_pedido (reserva gravada, Laravel chamado, pedido salvo) =====
    public Resultado criar(String chaveIdempotencia, CriarPedidoRequest requisicao) {
        validarChave(chaveIdempotencia);
        String hash = calcularHash(requisicao);

        Optional<Pedido> existente = repository.findByChaveIdempotencia(chaveIdempotencia);
        if (existente.isPresent()) {
            return reaproveitar(existente.get(), hash);
        }

        List<ItemEstoque> itens = requisicao.itens().stream()
                .map(item -> new ItemEstoque(item.variacaoId(), item.quantidade()))
                .toList();

        BigDecimal frete = estoque.cotarFrete(requisicao.cep(), itens);

        if (reservas.abrir(chaveIdempotencia, hash, itens) == ReservaEstoque.Status.CONFIRMADA) {
            return reaproveitar(buscarPorChave(chaveIdempotencia), hash);
        }

        PedidoEstoque pedidoEstoque = estoque.criarPedido(chaveIdempotencia, itens);

        if (pedidoEstoque.cancelado()) {
            reservas.encerrarCancelada(chaveIdempotencia, pedidoEstoque.id());
            throw ApiException.conflito(
                    "Idempotency-Key já usada em um pedido cancelado. Gere uma nova Idempotency-Key e envie o pedido novamente.");
        }

        Pedido pedido = new Pedido(requisicao.clienteNome(), requisicao.cep(), chaveIdempotencia, hash);
        pedidoEstoque.itens().forEach(item -> pedido.adicionarItem(
                new ItemPedido(item.variacaoId(), item.sku(), item.quantidade(), item.precoUnitario())));
        pedido.calcularTotais(frete);
        pedido.vincularPedidoEstoque(pedidoEstoque.id());

        return salvarNovo(pedido, hash, pedidoEstoque.id());
    }

    // ===== BLOCO 3: salva_ou_compensa (pedido, evento e reserva juntos) =====
    private Resultado salvarNovo(Pedido pedido, String hash, Long pedidoEstoqueId) {
        String chave = pedido.getChaveIdempotencia();
        try {
            PedidoResponse resposta = transacao.execute(status -> {
                Pedido salvo = repository.saveAndFlush(pedido);
                outbox.registrar(OutboxEvento.Tipo.PEDIDO_CRIADO, salvo);
                reservas.confirmar(chave, pedidoEstoqueId);
                return PedidoResponse.de(salvo);
            });
            return new Resultado(resposta, true);
        } catch (DataIntegrityViolationException corrida) {
            Optional<Pedido> vencedor = repository.findByChaveIdempotencia(chave);
            if (vencedor.isPresent()) {
                return reaproveitar(vencedor.get(), hash);
            }
            reservas.compensar(chave, pedidoEstoqueId);
            throw corrida;
        } catch (RuntimeException falha) {
            reservas.compensar(chave, pedidoEstoqueId);
            throw falha;
        }
    }

    private Resultado reaproveitar(Pedido existente, String hash) {
        if (!existente.getHashRequisicao().equals(hash)) {
            throw ApiException.naoProcessavel(
                    "Idempotency-Key já usada com um pedido diferente. Gere uma nova Idempotency-Key para um novo pedido.");
        }
        return new Resultado(PedidoResponse.de(existente), false);
    }

    // ===== BLOCO 4: consultas =====
    public PedidoResponse buscar(Long id) {
        return PedidoResponse.de(buscarEntidade(id));
    }

    public Page<PedidoResumoResponse> listar(StatusPedido status, Pageable paginacao) {
        Page<Pedido> pagina = status == null
                ? repository.findAll(paginacao)
                : repository.findByStatus(status, paginacao);
        return pagina.map(PedidoResumoResponse::de);
    }

    // ===== BLOCO 5: altera_status (só PAGO ou ENVIADO) =====
    @Transactional
    public PedidoResponse alterarStatus(Long id, StatusPedido novo) {
        if (novo == StatusPedido.CANCELADO) {
            throw ApiException.requisicaoInvalida("Para cancelar, use POST /api/pedidos/" + id + "/cancelar");
        }
        Pedido pedido = buscarEntidade(id);
        pedido.alterarStatus(novo);
        repository.flush();
        return PedidoResponse.de(pedido);
    }

    // ===== BLOCO 6: cancela (estoque devolvido antes, evento junto do status) =====
    public PedidoResponse cancelar(Long id) {
        Pedido pedido = buscarEntidade(id);
        pedido.garantirQuePodeCancelar();

        estoque.cancelarPedido(pedido.getPedidoEstoqueId());

        return transacao.execute(status -> {
            Pedido atual = buscarEntidade(id);
            atual.cancelar();
            repository.flush();
            outbox.registrar(OutboxEvento.Tipo.PEDIDO_CANCELADO, atual);
            return PedidoResponse.de(atual);
        });
    }

    // ===== BLOCO 7: auxiliares =====
    private Pedido buscarEntidade(Long id) {
        return repository.findComItensById(id)
                .orElseThrow(() -> ApiException.naoEncontrado("Pedido " + id + " não encontrado"));
    }

    private Pedido buscarPorChave(String chave) {
        return repository.findByChaveIdempotencia(chave)
                .orElseThrow(() -> ApiException.conflito("Esta Idempotency-Key já foi usada. Gere uma nova."));
    }

    private void validarChave(String chave) {
        if (chave == null || chave.isBlank() || chave.length() > TAMANHO_MAXIMO_CHAVE) {
            throw ApiException.requisicaoInvalida("Envie o header Idempotency-Key (até 100 caracteres).");
        }
    }

    private String calcularHash(CriarPedidoRequest requisicao) {
        String itens = requisicao.itens().stream()
                .sorted(Comparator.comparing(CriarPedidoRequest.Item::variacaoId)
                        .thenComparing(CriarPedidoRequest.Item::quantidade))
                .map(item -> item.variacaoId() + ":" + item.quantidade())
                .collect(Collectors.joining(","));
        String conteudo = requisicao.clienteNome().trim() + "|" + requisicao.cep() + "|" + itens;
        try {
            byte[] resumo = MessageDigest.getInstance("SHA-256").digest(conteudo.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(resumo);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponível", e);
        }
    }
}