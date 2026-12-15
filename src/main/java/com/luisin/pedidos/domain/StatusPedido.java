package com.luisin.pedidos.domain;

public enum StatusPedido {
    PENDENTE,
    PAGO,
    ENVIADO,
    CANCELADO;

    // ===== BLOCO 1: transicoes_permitidas (regras 3 e 4) =====
    public boolean podeMudarPara(StatusPedido novo) {
        return switch (this) {
            case PENDENTE -> novo == PAGO || novo == CANCELADO;
            case PAGO -> novo == ENVIADO;
            case ENVIADO, CANCELADO -> false;
        };
    }
}