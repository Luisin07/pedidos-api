package com.luisin.pedidos.service;

import com.luisin.pedidos.TestcontainersConfiguration;
import com.luisin.pedidos.client.EstoqueFreteClient;
import com.luisin.pedidos.client.EstoqueFreteClient.ItemReservado;
import com.luisin.pedidos.client.EstoqueFreteClient.PedidoEstoque;
import com.luisin.pedidos.domain.OutboxEvento;
import com.luisin.pedidos.domain.ReservaEstoque;
import com.luisin.pedidos.domain.StatusPedido;
import com.luisin.pedidos.dto.CriarPedidoRequest;
import com.luisin.pedidos.dto.PedidoResponse;
import com.luisin.pedidos.exception.ApiException;
import com.luisin.pedidos.repository.OutboxEventoRepository;
import com.luisin.pedidos.repository.PedidoRepository;
import com.luisin.pedidos.repository.ReservaEstoqueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ReservaEOutboxTest {

    // ===== BLOCO 1: postgres_real (só o Laravel é simulado) =====
    private static final CriarPedidoRequest REQUISICAO = new CriarPedidoRequest(
            "Ana Souza", "01310100", List.of(new CriarPedidoRequest.Item(1L, 2)));

    @Autowired
    private PedidoService service;

    @Autowired
    private PedidoRepository pedidos;

    @Autowired
    private ReservaEstoqueRepository reservas;

    @Autowired
    private OutboxEventoRepository outbox;

    @MockitoBean
    private EstoqueFreteClient estoque;

    @BeforeEach
    void prepararCenario() {
        outbox.deleteAll();
        reservas.deleteAll();
        pedidos.deleteAll();
        when(estoque.cotarFrete(anyString(), anyList())).thenReturn(new BigDecimal("16.60"));
        when(estoque.criarPedido(anyString(), anyList())).thenReturn(pedidoNoLaravel());
    }

    private PedidoEstoque pedidoNoLaravel() {
        return new PedidoEstoque(900L, false, List.of(
                new ItemReservado(1L, "CAMISA-M-AZUL", 2, new BigDecimal("59.90"))));
    }

    private ReservaEstoque.Status statusDaReserva(String chave) {
        return reservas.findByChaveIdempotencia(chave).orElseThrow().getStatus();
    }

    private LocalDate diaDoPedido(PedidoResponse pedido) {
        return pedido.criadoEm().atZoneSameInstant(ZoneId.of("America/Sao_Paulo")).toLocalDate();
    }

    // ===== BLOCO 2: gravacao_atomica (as três juntas, ou nenhuma) =====
    @Test
    void criarGravaPedidoEventoEReservaConfirmada() {
        PedidoResponse pedido = service.criar("int-1", REQUISICAO).pedido();

        assertThat(pedidos.count()).isEqualTo(1);
        assertThat(statusDaReserva("int-1")).isEqualTo(ReservaEstoque.Status.CONFIRMADA);
        assertThat(outbox.count()).isEqualTo(1);

        OutboxEvento evento = outbox.findAll().get(0);
        assertThat(evento.getStatus()).isEqualTo(OutboxEvento.Status.PENDENTE);
        assertThat(evento.getPedidoId()).isEqualTo(pedido.id());
        assertThat(evento.getPayload())
                .contains("\"eventId\":\"" + evento.getEventId() + "\"")
                .contains("\"tipo\":\"PEDIDO_CRIADO\"")
                .contains("\"total\":136.40")
                .contains("\"dataPedido\":\"" + diaDoPedido(pedido) + "\"");
    }

    @Test
    void reservaTomadaPeloReconciliadorDesfazPedidoEEvento() {
        when(estoque.criarPedido(anyString(), anyList())).thenAnswer(chamada -> {
            reservas.iniciarCompensacao("int-2", 900L);
            return pedidoNoLaravel();
        });

        assertThatThrownBy(() -> service.criar("int-2", REQUISICAO))
                .isInstanceOf(ApiException.class)
                .extracting("status").isEqualTo(HttpStatus.CONFLICT);

        assertThat(pedidos.count()).isZero();
        assertThat(outbox.count()).isZero();
        assertThat(statusDaReserva("int-2")).isEqualTo(ReservaEstoque.Status.COMPENSANDO);
        verify(estoque, never()).cancelarPedido(anyLong());
    }

    // ===== BLOCO 3: laravel_falhou (a reserva continua no banco) =====
    @Test
    void recusa422NaoApagaAReserva() {
        when(estoque.criarPedido(anyString(), anyList()))
                .thenThrow(ApiException.naoProcessavel("Estoque insuficiente"));

        assertThatThrownBy(() -> service.criar("int-3", REQUISICAO))
                .isInstanceOf(ApiException.class)
                .extracting("status").isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        assertThat(statusDaReserva("int-3")).isEqualTo(ReservaEstoque.Status.ABERTA);
        assertThat(pedidos.count()).isZero();
        assertThat(outbox.count()).isZero();
    }

    @Test
    void timeoutDeixaReservaAbertaERepetirAMesmaChaveConclui() {
        when(estoque.criarPedido(anyString(), anyList()))
                .thenThrow(ApiException.indisponivel("Laravel não respondeu"))
                .thenReturn(pedidoNoLaravel());

        assertThatThrownBy(() -> service.criar("int-4", REQUISICAO))
                .isInstanceOf(ApiException.class)
                .extracting("status").isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(statusDaReserva("int-4")).isEqualTo(ReservaEstoque.Status.ABERTA);

        assertThat(service.criar("int-4", REQUISICAO).criado()).isTrue();
        assertThat(statusDaReserva("int-4")).isEqualTo(ReservaEstoque.Status.CONFIRMADA);
        assertThat(outbox.count()).isEqualTo(1);
    }

    @Test
    void chaveDeReservaDesfeitaRetorna409SemCriarNoLaravel() {
        when(estoque.criarPedido(anyString(), anyList()))
                .thenThrow(ApiException.indisponivel("Laravel não respondeu"));
        assertThatThrownBy(() -> service.criar("int-5", REQUISICAO)).isInstanceOf(ApiException.class);
        reservas.marcarCompensada("int-5", 900L);

        assertThatThrownBy(() -> service.criar("int-5", REQUISICAO))
                .isInstanceOf(ApiException.class)
                .extracting("status").isEqualTo(HttpStatus.CONFLICT);
        verify(estoque).criarPedido(anyString(), anyList());
    }

    // ===== BLOCO 4: cancelamento (evento leva o dia da criação) =====
    @Test
    void cancelarGravaEventoComODiaDoPedido() {
        PedidoResponse pedido = service.criar("int-6", REQUISICAO).pedido();

        service.cancelar(pedido.id());

        assertThat(pedidos.findById(pedido.id()).orElseThrow().getStatus()).isEqualTo(StatusPedido.CANCELADO);
        List<OutboxEvento> cancelamentos = outbox.findAll().stream()
                .filter(evento -> evento.getTipo() == OutboxEvento.Tipo.PEDIDO_CANCELADO)
                .toList();
        assertThat(cancelamentos).hasSize(1);
        assertThat(cancelamentos.get(0).getPayload())
                .contains("\"dataPedido\":\"" + diaDoPedido(pedido) + "\"")
                .contains("\"total\":136.40");
    }
}