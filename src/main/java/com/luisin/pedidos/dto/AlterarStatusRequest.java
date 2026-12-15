package com.luisin.pedidos.dto;

import com.luisin.pedidos.domain.StatusPedido;
import jakarta.validation.constraints.NotNull;

// ===== BLOCO 1: corpo_alterar_status (só PAGO ou ENVIADO) =====
public record AlterarStatusRequest(
        @NotNull(message = "é obrigatório")
        StatusPedido status
) {
}