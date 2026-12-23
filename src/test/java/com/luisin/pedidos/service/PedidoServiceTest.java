package com.luisin.pedidos.service;

import com.luisin.pedidos.client.EstoqueFreteClient;
import com.luisin.pedidos.client.EstoqueFreteClient.ItemReservado;
import com.luisin.pedidos.client.EstoqueFreteClient.PedidoEstoque;
import com.luisin.pedidos.domain.OutboxEvento;
import com.luisin.pedidos.domain.Pedido;
import com.luisin.pedidos.domain.StatusPedido;
import com.luisin.pedidos.dto.CriarPedidoRequest;
import com.luisin.pedidos.dto.PedidoResponse;
import com.luisin.pedidos.exception.ApiException;
import com.luisin.pedidos.exception.RegraDeNegocioException;
import com.luisin.pedidos.repository.PedidoRepository;
import com.luisin.pedidos.repository.ReservaEstoqueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PedidoServiceTest {

    // ===== BLOCO 1: dubles_e_dados_de_teste =====
    @Mock
    private PedidoRepository repository;

    @Mock
    private EstoqueFreteClient estoque;

    @Mock
    private TransactionTemplate transacao;

    @Mock
    private ReservaEstoqueRepository reservas;

    @Mock
    private OutboxService outbox;

    private PedidoService service;

    @BeforeEach
    void montarService() {
        ReservaEstoqueService reservaService =
                new ReservaEstoqueService(reservas, estoque, JsonMapper.builder().build());
        service = new PedidoService(repository, estoque, transacao, reservaService, outbox);
    }

    private void transacaoExecuta() {
        when(transacao.execute(any()))
                .thenAnswer(chamada -> chamada.<TransactionCallback<Object>>getArgument(0).doInTransaction(null));
    }

    private static final CriarPedidoRequest REQUISICAO = new CriarPedidoRequest(
            "Ana Souza",
            "01310100",
            List.of(new CriarPedidoRequest.Item(1L, 2), new CriarPedidoRequest.Item(2L, 1)));

    private PedidoEstoque pedidoNoLaravel(boolean cancelado) {
        return new PedidoEstoque(900L, cancelado, List.of(
                new ItemReservado(1L, "CAMISA-M-AZUL", 2, new BigDecimal("59.90")),
                new ItemReservado(2L, "CAMISA-G-PRETA", 1, new BigDecimal("64.90"))));
    }

    private Pedido criarPedidoValido(String chave) {
        when(repository.findByChaveIdempotencia(chave)).thenReturn(Optional.empty());
        when(estoque.cotarFrete(anyString(), anyList())).thenReturn(new BigDecimal("16.60"));
        when(estoque.criarPedido(eq(chave), anyList())).thenReturn(pedidoNoLaravel(false));
        when(repository.saveAndFlush(any(Pedido.class))).thenAnswer(chamada -> chamada.getArgument(0));
        when(reservas.confirmar(chave, 900L)).thenReturn(1);
        transacaoExecuta();

        service.criar(chave, REQUISICAO);

        ArgumentCaptor<Pedido> salvo = ArgumentCaptor.forClass(Pedido.class);
        verify(repository).saveAndFlush(salvo.capture());
        clearInvocations(estoque, repository);
        return salvo.getValue();
    }

    private Pedido pedidoPendente() {
        Pedido pedido = new Pedido("Ana Souza", "01310100", "chave-x", "hash-x");
        pedido.vincularPedidoEstoque(900L);
        return pedido;
    }

    // ===== BLOCO 2: criacao (regra 1, idempotência e item 6) =====
    @Test
    void calculaTotalComPrecosDoLaravelMaisFrete() {
        when(repository.findByChaveIdempotencia("chave-1")).thenReturn(Optional.empty());
        when(estoque.cotarFrete(eq("01310100"), anyList())).thenReturn(new BigDecimal("16.60"));
        when(estoque.criarPedido(eq("chave-1"), anyList())).thenReturn(pedidoNoLaravel(false));
        when(repository.saveAndFlush(any(Pedido.class))).thenAnswer(chamada -> chamada.getArgument(0));
        when(reservas.confirmar("chave-1", 900L)).thenReturn(1);
        transacaoExecuta();

        PedidoService.Resultado resultado = service.criar("chave-1", REQUISICAO);

        assertThat(resultado.criado()).isTrue();
        assertThat(resultado.pedido().subtotal()).isEqualByComparingTo("184.70");
        assertThat(resultado.pedido().total()).isEqualByComparingTo("201.30");
        assertThat(resultado.pedido().status()).isEqualTo(StatusPedido.PENDENTE);
        verify(outbox).registrar(eq(OutboxEvento.Tipo.PEDIDO_CRIADO), any(Pedido.class));
    }

    @Test
    void mesmaChaveMesmoCorpoNaoChamaLaravelDeNovo() {
        Pedido salvo = criarPedidoValido("chave-2");
        when(repository.findByChaveIdempotencia("chave-2")).thenReturn(Optional.of(salvo));

        PedidoService.Resultado resultado = service.criar("chave-2", REQUISICAO);

        assertThat(resultado.criado()).isFalse();
        verifyNoInteractions(estoque);
    }

    @Test
    void mesmaChaveCorpoDiferenteRetorna422() {
        Pedido salvo = criarPedidoValido("chave-3");
        when(repository.findByChaveIdempotencia("chave-3")).thenReturn(Optional.of(salvo));
        CriarPedidoRequest outroPedido = new CriarPedidoRequest(
                "Ana Souza", "01310100", List.of(new CriarPedidoRequest.Item(1L, 9)));

        assertThatThrownBy(() -> service.criar("chave-3", outroPedido))
                .isInstanceOf(ApiException.class)
                .extracting("status").isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        verifyNoInteractions(estoque);
    }

    // ===== BLOCO 3: falhas_na_criacao (regra 6, itens 5 e 8) =====
    @Test
    void estoqueInsuficienteNaoSalvaPedido() {
        when(repository.findByChaveIdempotencia("chave-4")).thenReturn(Optional.empty());
        when(estoque.cotarFrete(anyString(), anyList())).thenReturn(new BigDecimal("16.60"));
        when(estoque.criarPedido(eq("chave-4"), anyList()))
                .thenThrow(ApiException.naoProcessavel("Estoque insuficiente para CAMISA-G-PRETA"));

        assertThatThrownBy(() -> service.criar("chave-4", REQUISICAO))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Estoque insuficiente");
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void laravelForaDoArAoCriarRetorna503() {
        when(repository.findByChaveIdempotencia("chave-5")).thenReturn(Optional.empty());
        when(estoque.cotarFrete(anyString(), anyList()))
                .thenThrow(ApiException.indisponivel("Serviço de estoque e frete indisponível"));

        assertThatThrownBy(() -> service.criar("chave-5", REQUISICAO))
                .isInstanceOf(ApiException.class)
                .extracting("status").isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        verify(estoque, never()).criarPedido(anyString(), anyList());
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void falhaAoSalvarCancelaPedidoNoLaravel() {
        when(repository.findByChaveIdempotencia("chave-6")).thenReturn(Optional.empty());
        when(estoque.cotarFrete(anyString(), anyList())).thenReturn(new BigDecimal("16.60"));
        when(estoque.criarPedido(eq("chave-6"), anyList())).thenReturn(pedidoNoLaravel(false));
        when(repository.saveAndFlush(any(Pedido.class))).thenThrow(new IllegalStateException("banco fora do ar"));
        when(reservas.iniciarCompensacao("chave-6", 900L)).thenReturn(1);
        transacaoExecuta();

        assertThatThrownBy(() -> service.criar("chave-6", REQUISICAO))
                .isInstanceOf(IllegalStateException.class);
        verify(estoque).cancelarPedido(900L);
        verify(reservas).marcarCompensada("chave-6", 900L);
    }

    @Test
    void falhaAoSalvarNaoCancelaSeReservaNaoEstaMaisAberta() {
        when(repository.findByChaveIdempotencia("chave-8")).thenReturn(Optional.empty());
        when(estoque.cotarFrete(anyString(), anyList())).thenReturn(new BigDecimal("16.60"));
        when(estoque.criarPedido(eq("chave-8"), anyList())).thenReturn(pedidoNoLaravel(false));
        when(repository.saveAndFlush(any(Pedido.class))).thenThrow(new IllegalStateException("banco fora do ar"));
        when(reservas.iniciarCompensacao("chave-8", 900L)).thenReturn(0);
        transacaoExecuta();

        assertThatThrownBy(() -> service.criar("chave-8", REQUISICAO))
                .isInstanceOf(IllegalStateException.class);
        verify(estoque, never()).cancelarPedido(900L);
    }

    @Test
    void chaveDePedidoCanceladoNoLaravelRetorna409() {
        when(repository.findByChaveIdempotencia("chave-7")).thenReturn(Optional.empty());
        when(estoque.cotarFrete(anyString(), anyList())).thenReturn(new BigDecimal("16.60"));
        when(estoque.criarPedido(eq("chave-7"), anyList())).thenReturn(pedidoNoLaravel(true));

        assertThatThrownBy(() -> service.criar("chave-7", REQUISICAO))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Gere uma nova Idempotency-Key")
                .extracting("status").isEqualTo(HttpStatus.CONFLICT);
        verify(repository, never()).saveAndFlush(any());
    }

    // ===== BLOCO 4: cancelamento (regra 3 e item 8) =====
    @Test
    void cancelarPendenteDevolveEstoqueEMarcaCancelado() {
        Pedido pedido = pedidoPendente();
        when(repository.findComItensById(1L)).thenReturn(Optional.of(pedido));
        transacaoExecuta();

        PedidoResponse resposta = service.cancelar(1L);

        assertThat(resposta.status()).isEqualTo(StatusPedido.CANCELADO);
        verify(estoque).cancelarPedido(900L);
        verify(outbox).registrar(OutboxEvento.Tipo.PEDIDO_CANCELADO, pedido);
    }

    @Test
    void cancelarPagoRetorna409SemChamarLaravel() {
        Pedido pedido = pedidoPendente();
        pedido.alterarStatus(StatusPedido.PAGO);
        when(repository.findComItensById(1L)).thenReturn(Optional.of(pedido));

        assertThatThrownBy(() -> service.cancelar(1L))
                .isInstanceOf(RegraDeNegocioException.class)
                .hasMessage("Pedido PAGO não pode ser cancelado");
        verifyNoInteractions(estoque);
    }

    @Test
    void laravelForaDoArAoCancelarMantemPedidoPendente() {
        Pedido pedido = pedidoPendente();
        when(repository.findComItensById(1L)).thenReturn(Optional.of(pedido));
        doThrow(ApiException.indisponivel("Serviço de estoque e frete indisponível"))
                .when(estoque).cancelarPedido(900L);

        assertThatThrownBy(() -> service.cancelar(1L))
                .isInstanceOf(ApiException.class)
                .extracting("status").isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(pedido.getStatus()).isEqualTo(StatusPedido.PENDENTE);
        verifyNoInteractions(transacao);
    }
}