package com.luisin.pedidos.job;

import com.luisin.pedidos.TestcontainersConfiguration;
import com.luisin.pedidos.client.EstoqueFreteClient;
import com.luisin.pedidos.client.EstoqueFreteClient.ItemReservado;
import com.luisin.pedidos.client.EstoqueFreteClient.PedidoEstoque;
import com.luisin.pedidos.domain.ReservaEstoque;
import com.luisin.pedidos.dto.CriarPedidoRequest;
import com.luisin.pedidos.exception.ApiException;
import com.luisin.pedidos.repository.OutboxEventoRepository;
import com.luisin.pedidos.repository.PedidoRepository;
import com.luisin.pedidos.repository.ReservaEstoqueRepository;
import com.luisin.pedidos.service.PedidoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ReconciliadorReservasTest {

    // ===== BLOCO 1: cenario (job chamado na mão, sem esperar relógio) =====
    private static final CriarPedidoRequest REQUISICAO = new CriarPedidoRequest(
            "Ana Souza", "01310100", List.of(new CriarPedidoRequest.Item(1L, 2)));
    private static final PedidoEstoque PEDIDO_NO_LARAVEL = new PedidoEstoque(900L, false, List.of(
            new ItemReservado(1L, "CAMISA-M-AZUL", 2, new BigDecimal("59.90"))));

    @Autowired
    private ReconciliadorReservas reconciliador;

    @Autowired
    private PedidoService service;

    @Autowired
    private PedidoRepository pedidos;

    @Autowired
    private ReservaEstoqueRepository reservas;

    @Autowired
    private OutboxEventoRepository outbox;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private EstoqueFreteClient estoque;

    @BeforeEach
    void prepararCenario() {
        outbox.deleteAll();
        reservas.deleteAll();
        pedidos.deleteAll();
        when(estoque.cotarFrete(anyString(), anyList())).thenReturn(new BigDecimal("16.60"));
    }

    private ReservaEstoque reserva(String chave) {
        return reservas.findByChaveIdempotencia(chave).orElseThrow();
    }

    private void criarComFalha(String chave) {
        assertThatThrownBy(() -> service.criar(chave, REQUISICAO)).isInstanceOf(ApiException.class);
        assertThat(reserva(chave).getStatus()).isEqualTo(ReservaEstoque.Status.ABERTA);
    }

    private void passarUmMinuto() {
        jdbc.update("UPDATE reservas_estoque SET atualizado_em = now() - interval '61 seconds'");
    }

    private void vencerEspera() {
        jdbc.update("UPDATE reservas_estoque SET proxima_tentativa_em = now() - interval '1 second'");
    }

    private Integer segundosDeEspera() {
        return jdbc.queryForObject(
                "SELECT extract(epoch FROM proxima_tentativa_em - atualizado_em)::int FROM reservas_estoque",
                Integer.class);
    }

    // ===== BLOCO 2: timeout (Laravel criou, mas a resposta não chegou) =====
    @Test
    void laravelCriouMasRespostaEstourouOTempoEntaoOEstoqueVolta() {
        AtomicInteger camisas = new AtomicInteger(10);
        when(estoque.criarPedido(anyString(), anyList()))
                .thenAnswer(chamada -> {
                    camisas.addAndGet(-2);
                    throw ApiException.indisponivel("Laravel não respondeu em 3 s");
                })
                .thenReturn(PEDIDO_NO_LARAVEL);
        doAnswer(chamada -> camisas.addAndGet(2)).when(estoque).cancelarPedido(900L);

        criarComFalha("rec-1");
        assertThat(camisas.get()).isEqualTo(8);

        reconciliador.reconciliar();
        assertThat(reserva("rec-1").getStatus()).isEqualTo(ReservaEstoque.Status.ABERTA);

        passarUmMinuto();
        reconciliador.reconciliar();

        assertThat(reserva("rec-1").getStatus()).isEqualTo(ReservaEstoque.Status.COMPENSADA);
        assertThat(camisas.get()).isEqualTo(10);
        assertThat(pedidos.count()).isZero();
        assertThat(outbox.count()).isZero();
    }

    // ===== BLOCO 3: falha_e_tenta_de_novo (espera dobra a cada vez) =====
    @Test
    void compensacaoFalhaNaPrimeiraVezEFuncionaDepois() {
        when(estoque.criarPedido(anyString(), anyList()))
                .thenThrow(ApiException.indisponivel("Laravel não respondeu em 3 s"))
                .thenReturn(PEDIDO_NO_LARAVEL);
        doThrow(ApiException.indisponivel("Laravel fora do ar"))
                .doThrow(ApiException.indisponivel("Laravel fora do ar"))
                .doNothing()
                .when(estoque).cancelarPedido(900L);
        criarComFalha("rec-2");
        passarUmMinuto();

        reconciliador.reconciliar();
        assertThat(reserva("rec-2").getStatus()).isEqualTo(ReservaEstoque.Status.COMPENSANDO);
        assertThat(reserva("rec-2").getTentativas()).isEqualTo(1);
        assertThat(reserva("rec-2").getUltimoErro()).contains("Laravel fora do ar");
        assertThat(segundosDeEspera()).isEqualTo(10);

        reconciliador.reconciliar();
        verify(estoque, times(1)).cancelarPedido(900L);

        vencerEspera();
        reconciliador.reconciliar();
        assertThat(reserva("rec-2").getTentativas()).isEqualTo(2);
        assertThat(segundosDeEspera()).isEqualTo(20);

        vencerEspera();
        reconciliador.reconciliar();
        assertThat(reserva("rec-2").getStatus()).isEqualTo(ReservaEstoque.Status.COMPENSADA);
        verify(estoque, times(3)).cancelarPedido(900L);
    }

    // ===== BLOCO 4: nada_a_desfazer =====
    @Test
    void recusa422DepoisDeUmMinutoEncerraSemCancelar() {
        when(estoque.criarPedido(anyString(), anyList()))
                .thenThrow(ApiException.naoProcessavel("Estoque insuficiente"));
        criarComFalha("rec-3");
        passarUmMinuto();

        reconciliador.reconciliar();

        assertThat(reserva("rec-3").getStatus()).isEqualTo(ReservaEstoque.Status.COMPENSADA);
        verify(estoque, never()).cancelarPedido(anyLong());
    }

    @Test
    void reservaConfirmadaNuncaEDesfeita() {
        when(estoque.criarPedido(anyString(), anyList())).thenReturn(PEDIDO_NO_LARAVEL);
        service.criar("rec-4", REQUISICAO);
        passarUmMinuto();

        reconciliador.reconciliar();

        assertThat(reserva("rec-4").getStatus()).isEqualTo(ReservaEstoque.Status.CONFIRMADA);
        assertThat(pedidos.count()).isEqualTo(1);
        verify(estoque, never()).cancelarPedido(anyLong());
    }
}