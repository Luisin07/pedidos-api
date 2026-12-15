package com.luisin.pedidos.client;

import com.luisin.pedidos.client.EstoqueFreteClient.ItemEstoque;
import com.luisin.pedidos.client.EstoqueFreteClient.PedidoEstoque;
import com.luisin.pedidos.exception.ApiException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EstoqueFreteClientHttpTest {

    // ===== BLOCO 1: laravel_falso_local (servidor HTTP do próprio Java) =====
    private static final List<ItemEstoque> ITENS = List.of(new ItemEstoque(1L, 2));

    private HttpServer servidor;

    @AfterEach
    void desligarServidor() {
        if (servidor != null) {
            servidor.stop(0);
        }
    }

    private EstoqueFreteClientHttp clienteNaPorta(int porta) {
        return new EstoqueFreteClientHttp("http://localhost:" + porta, "token-de-teste", 1);
    }

    private int laravelRespondendo(String rota, int status, String corpo, long atrasoMs) throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        servidor.createContext(rota, troca -> {
            troca.getRequestBody().readAllBytes();
            try {
                Thread.sleep(atrasoMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = corpo.getBytes(StandardCharsets.UTF_8);
            troca.getResponseHeaders().add("Content-Type", "application/json");
            troca.sendResponseHeaders(status, bytes.length);
            try (OutputStream saida = troca.getResponseBody()) {
                saida.write(bytes);
            }
        });
        servidor.start();
        return servidor.getAddress().getPort();
    }

    // ===== BLOCO 2: resposta_normal (preço e sku vêm do Laravel) =====
    @Test
    void leOPedidoDoLaravelComPrecoESku() throws IOException {
        int porta = laravelRespondendo("/api/orders", 201, """
                {"id": 42, "status": "placed", "total": "119.80",
                 "items": [{"product_variant_id": 1, "quantity": 2, "unit_price": "59.90",
                            "variant": {"id": 1, "sku": "CAMISA-M-AZUL"}}]}
                """, 0);

        PedidoEstoque pedido = clienteNaPorta(porta).criarPedido("chave-1", ITENS);

        assertThat(pedido.id()).isEqualTo(42L);
        assertThat(pedido.cancelado()).isFalse();
        assertThat(pedido.itens()).hasSize(1);
        assertThat(pedido.itens().get(0).sku()).isEqualTo("CAMISA-M-AZUL");
        assertThat(pedido.itens().get(0).precoUnitario()).isEqualByComparingTo("59.90");
    }

    // ===== BLOCO 3: falhas (422 repassa, lento e fora viram 503) =====
    @Test
    void recusaDoLaravelVira422ComOMesmoMotivo() throws IOException {
        int porta = laravelRespondendo("/api/orders", 422, """
                {"message": "Estoque insuficiente para CAMISA-G-PRETA: disponível 4, pedido 9.", "errors": {}}
                """, 0);

        assertThatThrownBy(() -> clienteNaPorta(porta).criarPedido("chave-2", ITENS))
                .isInstanceOf(ApiException.class)
                .hasMessage("Estoque insuficiente para CAMISA-G-PRETA: disponível 4, pedido 9.")
                .extracting("status").isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void laravelLentoEstouraOTimeoutERetorna503() throws IOException {
        int porta = laravelRespondendo("/api/freight/quote", 200, "{\"valor\": 16.6}", 2500);
        long inicio = System.currentTimeMillis();

        assertThatThrownBy(() -> clienteNaPorta(porta).cotarFrete("01310100", ITENS))
                .isInstanceOf(ApiException.class)
                .extracting("status").isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(System.currentTimeMillis() - inicio).isLessThan(2000);
    }

    @Test
    void laravelForaDoArRetorna503() throws IOException {
        int portaSemNinguem;
        try (ServerSocket socket = new ServerSocket(0)) {
            portaSemNinguem = socket.getLocalPort();
        }

        assertThatThrownBy(() -> clienteNaPorta(portaSemNinguem).cotarFrete("01310100", ITENS))
                .isInstanceOf(ApiException.class)
                .extracting("status").isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }
}