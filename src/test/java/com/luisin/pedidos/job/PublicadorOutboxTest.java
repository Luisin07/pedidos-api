package com.luisin.pedidos.job;

import com.luisin.pedidos.TestcontainersConfiguration;
import com.luisin.pedidos.client.EstoqueFreteClient;
import com.luisin.pedidos.client.EstoqueFreteClient.ItemReservado;
import com.luisin.pedidos.client.EstoqueFreteClient.PedidoEstoque;
import com.luisin.pedidos.config.AwsConfig;
import com.luisin.pedidos.domain.OutboxEvento;
import com.luisin.pedidos.dto.CriarPedidoRequest;
import com.luisin.pedidos.repository.OutboxEventoRepository;
import com.luisin.pedidos.repository.PedidoRepository;
import com.luisin.pedidos.repository.ReservaEstoqueRepository;
import com.luisin.pedidos.service.PedidoService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import software.amazon.awssdk.services.sns.SnsClient;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PublicadorOutboxTest {

    // ===== BLOCO 1: sns_falso_local (porta fechada é SNS fora) =====
    private static final String TOPICO = "arn:aws:sns:us-east-1:000000000000:pedidos-eventos";
    private static final String RESPOSTA_DO_SNS = """
            <PublishResponse xmlns="http://sns.amazonaws.com/doc/2010-03-31/">
              <PublishResult><MessageId>msg-1</MessageId></PublishResult>
              <ResponseMetadata><RequestId>req-1</RequestId></ResponseMetadata>
            </PublishResponse>
            """;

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

    private final List<String> recebidas = new CopyOnWriteArrayList<>();
    private HttpServer servidor;
    private SnsClient sns;
    private PublicadorOutbox publicador;
    private int porta;

    @BeforeEach
    void prepararCenario() throws IOException {
        outbox.deleteAll();
        reservas.deleteAll();
        pedidos.deleteAll();
        when(estoque.cotarFrete(anyString(), anyList())).thenReturn(new BigDecimal("16.60"));
        when(estoque.criarPedido(anyString(), anyList())).thenReturn(new PedidoEstoque(900L, false, List.of(
                new ItemReservado(1L, "CAMISA-M-AZUL", 2, new BigDecimal("59.90")))));

        try (ServerSocket socket = new ServerSocket(0)) {
            porta = socket.getLocalPort();
        }
        sns = new AwsConfig().snsClient("http://localhost:" + porta, "us-east-1");
        publicador = new PublicadorOutbox(outbox, sns, TOPICO);
    }

    @AfterEach
    void desligar() {
        sns.close();
        if (servidor != null) {
            servidor.stop(0);
        }
    }

    private void ligarSns() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("localhost", porta), 0);
        servidor.createContext("/", troca -> {
            String corpo = new String(troca.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            recebidas.add(URLDecoder.decode(corpo, StandardCharsets.UTF_8));
            byte[] resposta = RESPOSTA_DO_SNS.getBytes(StandardCharsets.UTF_8);
            troca.getResponseHeaders().add("Content-Type", "text/xml");
            troca.sendResponseHeaders(200, resposta.length);
            try (OutputStream saida = troca.getResponseBody()) {
                saida.write(resposta);
            }
        });
        servidor.start();
    }

    private void criarPedido(String chave) {
        service.criar(chave, new CriarPedidoRequest(
                "Ana Souza", "01310100", List.of(new CriarPedidoRequest.Item(1L, 2))));
    }

    private OutboxEvento unicoEvento() {
        assertThat(outbox.count()).isEqualTo(1);
        return outbox.findAll().get(0);
    }

    // ===== BLOCO 2: sns_fora_e_volta (o evento não se perde) =====
    @Test
    void comSnsForaEventoContinuaPendenteESaiQuandoVolta() throws IOException {
        criarPedido("pub-1");

        publicador.publicarPendentes();

        assertThat(unicoEvento().getStatus()).isEqualTo(OutboxEvento.Status.PENDENTE);
        assertThat(unicoEvento().getTentativas()).isEqualTo(1);

        ligarSns();
        jdbc.update("UPDATE outbox_eventos SET proxima_tentativa_em = now() - interval '1 second'");
        publicador.publicarPendentes();

        assertThat(unicoEvento().getStatus()).isEqualTo(OutboxEvento.Status.PUBLICADO);
        assertThat(unicoEvento().getPublicadoEm()).isNotNull();
        assertThat(recebidas).hasSize(1);
        assertThat(recebidas.get(0)).contains(TOPICO).contains(unicoEvento().getEventId().toString());
    }

    // ===== BLOCO 3: publicado_uma_vez =====
    @Test
    void eventoPublicadoNaoSaiDeNovo() throws IOException {
        ligarSns();
        criarPedido("pub-2");

        publicador.publicarPendentes();
        publicador.publicarPendentes();

        assertThat(recebidas).hasSize(1);
    }
}