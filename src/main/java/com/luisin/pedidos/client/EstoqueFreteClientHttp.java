package com.luisin.pedidos.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.luisin.pedidos.exception.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

@Component
@Profile("!fake")
public class EstoqueFreteClientHttp implements EstoqueFreteClient {

    private static final Logger log = LoggerFactory.getLogger(EstoqueFreteClientHttp.class);
    private static final String INDISPONIVEL =
            "Serviço de estoque e frete indisponível no momento. Tente novamente em instantes.";

    private final RestClient http;

    // ===== BLOCO 1: configura_cliente (url, token e timeout do ambiente) =====
    public EstoqueFreteClientHttp(
            @Value("${estoque.api.url}") String url,
            @Value("${estoque.api.token}") String token,
            @Value("${estoque.api.timeout-segundos:3}") long timeoutSegundos) {
        Duration timeout = Duration.ofSeconds(timeoutSegundos);
        HttpClient clienteJava = HttpClient.newBuilder().connectTimeout(timeout).build();
        JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(clienteJava);
        fabrica.setReadTimeout(timeout);

        this.http = RestClient.builder()
                .baseUrl(url)
                .requestFactory(fabrica)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    // ===== BLOCO 2: cota_frete =====
    @Override
    public BigDecimal cotarFrete(String cep, List<ItemEstoque> itens) {
        CotacaoLaravel cotacao = executar(() -> http.post()
                .uri("/api/freight/quote")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("cep", cep, "items", paraLaravel(itens)))
                .retrieve()
                .body(CotacaoLaravel.class));
        return cotacao.valor().setScale(2, RoundingMode.HALF_UP);
    }

    // ===== BLOCO 3: cria_pedido (repassa a mesma Idempotency-Key) =====
    @Override
    public PedidoEstoque criarPedido(String chaveIdempotencia, List<ItemEstoque> itens) {
        PedidoLaravel pedido = executar(() -> http.post()
                .uri("/api/orders")
                .header("Idempotency-Key", chaveIdempotencia)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("items", paraLaravel(itens)))
                .retrieve()
                .body(PedidoLaravel.class));

        List<ItemReservado> reservados = pedido.items().stream()
                .map(item -> new ItemReservado(
                        item.variacaoId(),
                        item.variant() == null ? null : item.variant().sku(),
                        item.quantity(),
                        item.precoUnitario()))
                .toList();
        return new PedidoEstoque(pedido.id(), "cancelled".equals(pedido.status()), reservados);
    }

    // ===== BLOCO 4: cancela_pedido (Laravel devolve estoque uma vez) =====
    @Override
    public void cancelarPedido(Long pedidoEstoqueId) {
        executar(() -> http.post()
                .uri("/api/orders/{id}/cancel", pedidoEstoqueId)
                .retrieve()
                .toBodilessEntity());
    }

    // ===== BLOCO 5: traduz_erros (422 repassa motivo, resto vira 503) =====
    private <T> T executar(Supplier<T> chamada) {
        try {
            return chamada.get();
        } catch (RestClientResponseException erro) {
            if (erro.getStatusCode().value() == 422) {
                throw ApiException.naoProcessavel(motivoDaRecusa(erro));
            }
            log.error("Laravel respondeu {}: {}", erro.getStatusCode().value(), erro.getResponseBodyAsString());
            throw ApiException.indisponivel(INDISPONIVEL);
        } catch (ResourceAccessException erro) {
            log.error("Laravel não respondeu dentro do timeout ou está fora do ar", erro);
            throw ApiException.indisponivel(INDISPONIVEL);
        }
    }

    private String motivoDaRecusa(RestClientResponseException erro) {
        try {
            ErroLaravel corpo = erro.getResponseBodyAs(ErroLaravel.class);
            if (corpo != null && corpo.message() != null) {
                return corpo.message();
            }
        } catch (RuntimeException ignorado) {
            log.warn("Resposta 422 do Laravel sem corpo legível: {}", erro.getResponseBodyAsString());
        }
        return "Pedido recusado pelo serviço de estoque.";
    }

    private List<Map<String, Object>> paraLaravel(List<ItemEstoque> itens) {
        return itens.stream()
                .map(item -> Map.<String, Object>of("variant_id", item.variacaoId(), "quantity", item.quantidade()))
                .toList();
    }

    // ===== BLOCO 6: formatos_do_laravel (snake_case, ignora campos extras) =====
    @JsonIgnoreProperties(ignoreUnknown = true)
    record CotacaoLaravel(BigDecimal valor) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PedidoLaravel(Long id, String status, List<ItemLaravel> items) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ItemLaravel(
            @JsonProperty("product_variant_id") Long variacaoId,
            Integer quantity,
            @JsonProperty("unit_price") BigDecimal precoUnitario,
            VariacaoLaravel variant) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record VariacaoLaravel(String sku) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ErroLaravel(String message) {
    }
}