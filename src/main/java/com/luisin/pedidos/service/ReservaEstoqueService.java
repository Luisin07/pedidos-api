package com.luisin.pedidos.service;

import com.luisin.pedidos.client.EstoqueFreteClient;
import com.luisin.pedidos.client.EstoqueFreteClient.ItemEstoque;
import com.luisin.pedidos.domain.ReservaEstoque;
import com.luisin.pedidos.exception.ApiException;
import com.luisin.pedidos.repository.ReservaEstoqueRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Optional;

@Service
public class ReservaEstoqueService {

    // ===== BLOCO 1: dependencias =====
    private static final Logger log = LoggerFactory.getLogger(ReservaEstoqueService.class);

    private final ReservaEstoqueRepository repository;
    private final EstoqueFreteClient estoque;
    private final ObjectMapper json;

    public ReservaEstoqueService(ReservaEstoqueRepository repository, EstoqueFreteClient estoque, ObjectMapper json) {
        this.repository = repository;
        this.estoque = estoque;
        this.json = json;
    }

    // ===== BLOCO 2: abre_reserva (gravada antes de chamar o Laravel) =====
    public ReservaEstoque.Status abrir(String chave, String hash, List<ItemEstoque> itens) {
        Optional<ReservaEstoque> existente = repository.findByChaveIdempotencia(chave);
        if (existente.isPresent()) {
            return retomar(existente.get(), hash);
        }
        try {
            repository.saveAndFlush(new ReservaEstoque(chave, hash, json.writeValueAsString(itens)));
            return ReservaEstoque.Status.ABERTA;
        } catch (DataIntegrityViolationException corrida) {
            ReservaEstoque vencedora = repository.findByChaveIdempotencia(chave).orElseThrow(() -> corrida);
            return retomar(vencedora, hash);
        }
    }

    // ===== BLOCO 3: retoma_reserva (mesma chave chegou de novo) =====
    private ReservaEstoque.Status retomar(ReservaEstoque reserva, String hash) {
        String chave = reserva.getChaveIdempotencia();
        if (!reserva.getHashRequisicao().equals(hash)) {
            throw ApiException.naoProcessavel(
                    "Idempotency-Key já usada com um pedido diferente. Gere uma nova Idempotency-Key para um novo pedido.");
        }
        if (repository.renovar(chave) == 1) {
            return ReservaEstoque.Status.ABERTA;
        }
        boolean confirmada = repository.findByChaveIdempotencia(chave)
                .filter(atual -> atual.getStatus() == ReservaEstoque.Status.CONFIRMADA)
                .isPresent();
        if (confirmada) {
            return ReservaEstoque.Status.CONFIRMADA;
        }
        throw reservaDesfeita();
    }

    // ===== BLOCO 4: confirma_reserva (na mesma transação do pedido) =====
    @Transactional(propagation = Propagation.MANDATORY)
    public void confirmar(String chave, Long pedidoEstoqueId) {
        if (repository.confirmar(chave, pedidoEstoqueId) == 0) {
            throw reservaDesfeita();
        }
    }

    // ===== BLOCO 5: desfaz_reserva (se falhar, fica para o reconciliador) =====
    public void compensar(String chave, Long pedidoEstoqueId) {
        try {
            if (repository.iniciarCompensacao(chave, pedidoEstoqueId) == 0) {
                return;
            }
            estoque.cancelarPedido(pedidoEstoqueId);
            repository.marcarCompensada(chave, pedidoEstoqueId);
        } catch (RuntimeException erro) {
            log.warn("Compensação imediata da reserva {} falhou; continua pendente no banco", chave, erro);
        }
    }

    public void encerrarCancelada(String chave, Long pedidoEstoqueId) {
        repository.marcarCompensada(chave, pedidoEstoqueId);
    }

    private ApiException reservaDesfeita() {
        return ApiException.conflito(
                "A reserva desta Idempotency-Key foi desfeita. Gere uma nova Idempotency-Key e envie o pedido novamente.");
    }
}