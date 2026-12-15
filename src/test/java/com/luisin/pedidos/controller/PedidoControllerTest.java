package com.luisin.pedidos.controller;

import com.jayway.jsonpath.JsonPath;
import com.luisin.pedidos.TestcontainersConfiguration;
import com.luisin.pedidos.client.EstoqueFreteClient;
import com.luisin.pedidos.client.EstoqueFreteClient.ItemReservado;
import com.luisin.pedidos.client.EstoqueFreteClient.PedidoEstoque;
import com.luisin.pedidos.repository.PedidoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PedidoControllerTest {

    // ===== BLOCO 1: api_real_com_postgres_real (só o Laravel é simulado) =====
    private static final String PEDIDO_COM_PRECO_FALSO = """
            {"clienteNome": "Ana Souza", "cep": "01310100",
             "itens": [{"variacaoId": 1, "quantidade": 2, "precoUnitario": 0.01}]}
            """;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private PedidoRepository repository;

    @MockitoBean
    private EstoqueFreteClient estoque;

    @BeforeEach
    void prepararCenario() {
        repository.deleteAll();
        when(estoque.cotarFrete(anyString(), anyList())).thenReturn(new BigDecimal("16.60"));
        when(estoque.criarPedido(anyString(), anyList())).thenReturn(new PedidoEstoque(
                900L, false, List.of(new ItemReservado(1L, "CAMISA-M-AZUL", 2, new BigDecimal("59.90")))));
    }

    private ResultActions criar(String chave, String corpo) throws Exception {
        return mvc.perform(post("/api/pedidos")
                .header("Idempotency-Key", chave)
                .contentType(MediaType.APPLICATION_JSON)
                .content(corpo));
    }

    private long criarERetornarId(String chave) throws Exception {
        String resposta = criar(chave, PEDIDO_COM_PRECO_FALSO).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(resposta, "$.id")).longValue();
    }

    private void marcarComoPago(long id) throws Exception {
        mvc.perform(patch("/api/pedidos/{id}/status", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"PAGO\"}"))
                .andExpect(status().isOk());
    }

    // ===== BLOCO 2: criacao (regras 1, 2 e 5) =====
    @Test
    void criaPedidoIgnorandoPrecoEnviadoPeloCliente() throws Exception {
        criar("it-1", PEDIDO_COM_PRECO_FALSO)
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", containsString("/api/pedidos/")))
                .andExpect(jsonPath("$.status").value("PENDENTE"))
                .andExpect(content().string(containsString("\"subtotal\":119.80")))
                .andExpect(content().string(containsString("\"valorFrete\":16.60")))
                .andExpect(content().string(containsString("\"total\":136.40")));
    }

    @Test
    void pedidoSemItensRetorna400() throws Exception {
        criar("it-2", """
                {"clienteNome": "Ana Souza", "cep": "01310100", "itens": []}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.caminho").value("/api/pedidos"));
        verify(estoque, never()).criarPedido(anyString(), anyList());
    }

    @Test
    void quantidadeZeroRetorna400() throws Exception {
        criar("it-3", """
                {"clienteNome": "Ana Souza", "cep": "01310100", "itens": [{"variacaoId": 1, "quantidade": 0}]}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.erro", containsString("itens[0].quantidade")));
    }

    @Test
    void mesmaChaveNaoDuplicaPedido() throws Exception {
        criar("it-4", PEDIDO_COM_PRECO_FALSO).andExpect(status().isCreated());
        criar("it-4", PEDIDO_COM_PRECO_FALSO).andExpect(status().isOk());

        assertThat(repository.count()).isEqualTo(1);
        verify(estoque, times(1)).criarPedido(anyString(), anyList());
    }

    // ===== BLOCO 3: status_e_consulta (regra 3 e 404) =====
    @Test
    void cancelarPedidoPagoRetorna409() throws Exception {
        long id = criarERetornarId("it-5");
        marcarComoPago(id);

        mvc.perform(post("/api/pedidos/{id}/cancelar", id))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.erro", containsString("PAGO")));
        verify(estoque, never()).cancelarPedido(any());
    }

    @Test
    void pedidoInexistenteRetorna404() throws Exception {
        mvc.perform(get("/api/pedidos/{id}", 999999))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    // ===== BLOCO 4: listagem (filtro por status e paginação) =====
    @Test
    void listagemFiltraPorStatusEPagina() throws Exception {
        criarERetornarId("it-6");
        criarERetornarId("it-7");
        marcarComoPago(criarERetornarId("it-8"));

        mvc.perform(get("/api/pedidos").param("status", "PENDENTE").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].status").value("PENDENTE"))
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.page.totalPages").value(2));
    }
}