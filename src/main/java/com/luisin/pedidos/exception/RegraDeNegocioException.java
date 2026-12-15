package com.luisin.pedidos.exception;

// ===== BLOCO 1: erro_regra_negocio (vira resposta 409) =====
public class RegraDeNegocioException extends RuntimeException {

    public RegraDeNegocioException(String mensagem) {
        super(mensagem);
    }
}