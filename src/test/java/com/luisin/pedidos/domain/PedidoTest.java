package com.luisin.pedidos.domain;

import com.luisin.pedidos.exception.RegraDeNegocioException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PedidoTest {

    // ===== BLOCO 1: monta_pedido_de_teste =====
    private Pedido novoPedido() {
        Pedido pedido = new Pedido("Ana Souza", "01310100", "chave-teste", "hash-teste");
        pedido.adicionarItem(new ItemPedido(1L, "CAMISA-M-AZUL", 2, new BigDecimal("59.90")));
        pedido.adicionarItem(new ItemPedido(2L, "CAMISA-G-PRETA", 1, new BigDecimal("64.90")));
        return pedido;
    }

    // ===== BLOCO 2: regra_1_total (soma dos itens mais frete) =====
    @Test
    void totalEhSomaDosItensMaisFrete() {
        Pedido pedido = novoPedido();

        pedido.calcularTotais(new BigDecimal("16.60"));

        assertThat(pedido.getSubtotal()).isEqualByComparingTo("184.70");
        assertThat(pedido.getTotal()).isEqualByComparingTo("201.30");
    }

    // ===== BLOCO 3: regras_3_e_4 (transições de status) =====
    @Test
    void fluxoNormalVaiDePendenteParaPagoEEnviado() {
        Pedido pedido = novoPedido();

        pedido.alterarStatus(StatusPedido.PAGO);
        pedido.alterarStatus(StatusPedido.ENVIADO);

        assertThat(pedido.getStatus()).isEqualTo(StatusPedido.ENVIADO);
    }

    @Test
    void canceladoNaoPodeVirarPago() {
        Pedido pedido = novoPedido();
        pedido.cancelar();

        assertThatThrownBy(() -> pedido.alterarStatus(StatusPedido.PAGO))
                .isInstanceOf(RegraDeNegocioException.class)
                .hasMessage("Transição de status inválida: CANCELADO → PAGO");
    }

    @Test
    void pedidoPagoNaoPodeSerCancelado() {
        Pedido pedido = novoPedido();
        pedido.alterarStatus(StatusPedido.PAGO);

        assertThatThrownBy(pedido::cancelar)
                .isInstanceOf(RegraDeNegocioException.class)
                .hasMessage("Pedido PAGO não pode ser cancelado");
        assertThat(pedido.getStatus()).isEqualTo(StatusPedido.PAGO);
    }
}