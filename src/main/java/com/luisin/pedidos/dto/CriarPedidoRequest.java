package com.luisin.pedidos.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

// ===== BLOCO 1: corpo_criar_pedido (sem preço: servidor calcula) =====
public record CriarPedidoRequest(
        @NotBlank(message = "é obrigatório")
        @Size(max = 150, message = "deve ter no máximo 150 caracteres")
        String clienteNome,

        @NotBlank(message = "é obrigatório")
        @Pattern(regexp = "\\d{8}", message = "deve ter 8 dígitos, só números")
        String cep,

        @NotEmpty(message = "o pedido precisa ter pelo menos 1 item")
        List<@Valid @NotNull(message = "item não pode ser nulo") Item> itens
) {

    // ===== BLOCO 2: item_do_pedido (regra 2: quantidade maior que zero) =====
    public record Item(
            @NotNull(message = "é obrigatório")
            @Positive(message = "deve ser maior que zero")
            Long variacaoId,

            @NotNull(message = "é obrigatório")
            @Positive(message = "deve ser maior que zero")
            Integer quantidade
    ) {
    }
}