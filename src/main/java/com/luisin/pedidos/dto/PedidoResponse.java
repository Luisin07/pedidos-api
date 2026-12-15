package com.luisin.pedidos.dto;

import com.luisin.pedidos.domain.ItemPedido;
import com.luisin.pedidos.domain.Pedido;
import com.luisin.pedidos.domain.StatusPedido;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

// ===== BLOCO 1: resposta_pedido (nunca expõe a entidade direto) =====
public record PedidoResponse(
        Long id,
        String clienteNome,
        String cep,
        StatusPedido status,
        BigDecimal subtotal,
        BigDecimal valorFrete,
        BigDecimal total,
        OffsetDateTime criadoEm,
        OffsetDateTime atualizadoEm,
        List<Item> itens
) {

    // ===== BLOCO 2: item_da_resposta =====
    public record Item(
            Long variacaoId,
            String skuVariacao,
            Integer quantidade,
            BigDecimal precoUnitario,
            BigDecimal subtotal
    ) {

        static Item de(ItemPedido item) {
            return new Item(
                    item.getVariacaoId(),
                    item.getSkuVariacao(),
                    item.getQuantidade(),
                    item.getPrecoUnitario(),
                    item.getSubtotal()
            );
        }
    }

    // ===== BLOCO 3: converte_entidade_em_resposta =====
    public static PedidoResponse de(Pedido pedido) {
        return new PedidoResponse(
                pedido.getId(),
                pedido.getClienteNome(),
                pedido.getCep(),
                pedido.getStatus(),
                pedido.getSubtotal(),
                pedido.getValorFrete(),
                pedido.getTotal(),
                pedido.getCriadoEm(),
                pedido.getAtualizadoEm(),
                pedido.getItens().stream().map(Item::de).toList()
        );
    }
}