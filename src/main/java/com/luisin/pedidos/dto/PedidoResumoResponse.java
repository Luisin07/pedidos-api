package com.luisin.pedidos.dto;

import com.luisin.pedidos.domain.Pedido;
import com.luisin.pedidos.domain.StatusPedido;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

// ===== BLOCO 1: resumo_para_listagem (sem itens, evita consulta extra) =====
public record PedidoResumoResponse(
        Long id,
        String clienteNome,
        StatusPedido status,
        BigDecimal total,
        OffsetDateTime criadoEm
) {

    public static PedidoResumoResponse de(Pedido pedido) {
        return new PedidoResumoResponse(
                pedido.getId(),
                pedido.getClienteNome(),
                pedido.getStatus(),
                pedido.getTotal(),
                pedido.getCriadoEm()
        );
    }
}