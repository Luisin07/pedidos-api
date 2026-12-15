package com.luisin.pedidos.exception;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.stream.Collectors;

@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    // ===== BLOCO 1: formato_unico_de_erro =====
    public record ErroResponse(int status, String erro, String caminho) {
    }

    private ResponseEntity<ErroResponse> responder(HttpStatusCode status, String mensagem, HttpServletRequest requisicao) {
        return ResponseEntity.status(status)
                .body(new ErroResponse(status.value(), mensagem, requisicao.getRequestURI()));
    }

    // ===== BLOCO 2: erros_do_projeto (regras, 404, 422, 503) =====
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ErroResponse> api(ApiException erro, HttpServletRequest requisicao) {
        return responder(erro.getStatus(), erro.getMessage(), requisicao);
    }

    @ExceptionHandler(RegraDeNegocioException.class)
    public ResponseEntity<ErroResponse> regra(RegraDeNegocioException erro, HttpServletRequest requisicao) {
        return responder(HttpStatus.CONFLICT, erro.getMessage(), requisicao);
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ErroResponse> concorrencia(OptimisticLockingFailureException erro, HttpServletRequest requisicao) {
        return responder(HttpStatus.CONFLICT,
                "O pedido foi alterado por outra requisição. Consulte de novo e tente outra vez.", requisicao);
    }

    // ===== BLOCO 3: erros_de_entrada (sempre 400) =====
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErroResponse> validacao(MethodArgumentNotValidException erro, HttpServletRequest requisicao) {
        String mensagem = erro.getBindingResult().getFieldErrors().stream()
                .map(campo -> campo.getField() + ": " + campo.getDefaultMessage())
                .sorted()
                .collect(Collectors.joining("; "));
        return responder(HttpStatus.BAD_REQUEST, mensagem, requisicao);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErroResponse> corpoInvalido(HttpMessageNotReadableException erro, HttpServletRequest requisicao) {
        return responder(HttpStatus.BAD_REQUEST,
                "Corpo da requisição inválido. Confira o JSON e os valores aceitos.", requisicao);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErroResponse> parametroInvalido(MethodArgumentTypeMismatchException erro, HttpServletRequest requisicao) {
        return responder(HttpStatus.BAD_REQUEST,
                "Parâmetro '" + erro.getName() + "' com valor inválido: '" + erro.getValue() + "'", requisicao);
    }

    // ===== BLOCO 4: demais_erros (nunca expõe detalhe interno) =====
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErroResponse> inesperado(Exception erro, HttpServletRequest requisicao) {
        if (erro instanceof ErrorResponse respostaDoSpring) {
            String detalhe = respostaDoSpring.getBody().getDetail();
            return responder(respostaDoSpring.getStatusCode(), detalhe, requisicao);
        }
        log.error("Erro inesperado em {}", requisicao.getRequestURI(), erro);
        return responder(HttpStatus.INTERNAL_SERVER_ERROR,
                "Erro interno. Tente novamente em instantes.", requisicao);
    }
}