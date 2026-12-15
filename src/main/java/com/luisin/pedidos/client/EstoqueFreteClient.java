package com.luisin.pedidos.client;

import java.math.BigDecimal;
import java.util.List;

// ===== BLOCO 1: contrato_com_laravel (o quê, não o como) =====
public interface EstoqueFreteClient {

    BigDecimal cotarFrete(String cep, List<ItemEstoque> itens);

    PedidoEstoque criarPedido(String chaveIdempotencia, List<ItemEstoque> itens);

    void cancelarPedido(Long pedidoEstoqueId);

    // ===== BLOCO 2: dados_trocados_com_laravel =====
    record ItemEstoque(Long variacaoId, Integer quantidade) {
    }

    record ItemReservado(Long variacaoId, String sku, Integer quantidade, BigDecimal precoUnitario) {
    }

    record PedidoEstoque(Long id, boolean cancelado, List<ItemReservado> itens) {
    }
}