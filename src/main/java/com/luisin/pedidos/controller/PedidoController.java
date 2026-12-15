package com.luisin.pedidos.controller;

import com.luisin.pedidos.domain.StatusPedido;
import com.luisin.pedidos.dto.AlterarStatusRequest;
import com.luisin.pedidos.dto.CriarPedidoRequest;
import com.luisin.pedidos.dto.PedidoResponse;
import com.luisin.pedidos.dto.PedidoResumoResponse;
import com.luisin.pedidos.service.PedidoService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api/pedidos")
public class PedidoController {

    private final PedidoService service;

    public PedidoController(PedidoService service) {
        this.service = service;
    }

    // ===== BLOCO 1: cria_pedido (201 novo, 200 repetido) =====
    @PostMapping
    public ResponseEntity<PedidoResponse> criar(
            @RequestHeader(name = "Idempotency-Key", required = false) String chaveIdempotencia,
            @Valid @RequestBody CriarPedidoRequest requisicao) {
        PedidoService.Resultado resultado = service.criar(chaveIdempotencia, requisicao);
        if (resultado.criado()) {
            URI local = URI.create("/api/pedidos/" + resultado.pedido().id());
            return ResponseEntity.created(local).body(resultado.pedido());
        }
        return ResponseEntity.ok(resultado.pedido());
    }

    // ===== BLOCO 2: consultas (lista paginada, mais novos primeiro) =====
    @GetMapping("/{id}")
    public PedidoResponse buscar(@PathVariable Long id) {
        return service.buscar(id);
    }

    @GetMapping
    public PagedModel<PedidoResumoResponse> listar(
            @RequestParam(required = false) StatusPedido status,
            @PageableDefault(size = 20, sort = "criadoEm", direction = Sort.Direction.DESC) Pageable paginacao) {
        return new PagedModel<>(service.listar(status, paginacao));
    }

    // ===== BLOCO 3: muda_status_e_cancela =====
    @PatchMapping("/{id}/status")
    public PedidoResponse alterarStatus(@PathVariable Long id, @Valid @RequestBody AlterarStatusRequest requisicao) {
        return service.alterarStatus(id, requisicao.status());
    }

    @PostMapping("/{id}/cancelar")
    public PedidoResponse cancelar(@PathVariable Long id) {
        return service.cancelar(id);
    }
}