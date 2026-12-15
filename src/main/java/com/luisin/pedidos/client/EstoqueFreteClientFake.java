package com.luisin.pedidos.client;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@Component
@Profile("fake")
public class EstoqueFreteClientFake implements EstoqueFreteClient {

    // ===== BLOCO 1: memoria_do_fake (simula idempotência do Laravel) =====
    private final Map<String, PedidoEstoque> pedidosPorChave = new ConcurrentHashMap<>();
    private final Set<Long> cancelados = ConcurrentHashMap.newKeySet();
    private final AtomicLong sequencia = new AtomicLong(1000);

    // ===== BLOCO 2: frete_fixo =====
    @Override
    public BigDecimal cotarFrete(String cep, List<ItemEstoque> itens) {
        return new BigDecimal("15.00");
    }

    // ===== BLOCO 3: cria_pedido (mesma chave, mesmo pedido) =====
    @Override
    public PedidoEstoque criarPedido(String chaveIdempotencia, List<ItemEstoque> itens) {
        PedidoEstoque pedido = pedidosPorChave.computeIfAbsent(chaveIdempotencia, chave -> new PedidoEstoque(
                sequencia.incrementAndGet(),
                false,
                itens.stream()
                        .map(item -> new ItemReservado(item.variacaoId(), "FAKE-" + item.variacaoId(), item.quantidade(), new BigDecimal("50.00")))
                        .toList()
        ));
        return new PedidoEstoque(pedido.id(), cancelados.contains(pedido.id()), pedido.itens());
    }

    // ===== BLOCO 4: cancela_pedido (idempotente: cancelar duas vezes, ok) =====
    @Override
    public void cancelarPedido(Long pedidoEstoqueId) {
        cancelados.add(pedidoEstoqueId);
    }
}