package com.luisin.pedidos.job;

import com.luisin.pedidos.client.EstoqueFreteClient;
import com.luisin.pedidos.client.EstoqueFreteClient.ItemEstoque;
import com.luisin.pedidos.client.EstoqueFreteClient.PedidoEstoque;
import com.luisin.pedidos.domain.ReservaEstoque;
import com.luisin.pedidos.exception.ApiException;
import com.luisin.pedidos.repository.ReservaEstoqueRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Optional;

@Component
public class ReconciliadorReservas {

    // ===== BLOCO 1: dependencias =====
    private static final Logger log = LoggerFactory.getLogger(ReconciliadorReservas.class);
    private static final int TENTATIVAS_ATE_ALERTAR = 10;
    private static final long ESPERA_INICIAL_SEGUNDOS = 10;
    private static final long ESPERA_MAXIMA_SEGUNDOS = 300;

    private final ReservaEstoqueRepository repository;
    private final EstoqueFreteClient estoque;
    private final ObjectMapper json;

    public ReconciliadorReservas(ReservaEstoqueRepository repository, EstoqueFreteClient estoque, ObjectMapper json) {
        this.repository = repository;
        this.estoque = estoque;
        this.json = json;
    }

    // ===== BLOCO 2: procura_reservas_paradas (só segue quem tomou a linha) =====
    @Scheduled(fixedDelayString = "${jobs.reconciliador.intervalo-ms:10000}")
    public void reconciliar() {
        for (ReservaEstoque reserva : repository.buscarParadas()) {
            if (repository.tomar(reserva.getId()) == 1) {
                desfazer(reserva);
            }
        }
    }

    // ===== BLOCO 3: desfaz_no_laravel =====
    private void desfazer(ReservaEstoque reserva) {
        try {
            Optional<Long> pedidoEstoqueId = descobrirPedidoEstoque(reserva);
            pedidoEstoqueId.ifPresent(estoque::cancelarPedido);
            repository.encerrar(reserva.getId());
            log.info("Reserva {} desfeita pelo reconciliador", reserva.getChaveIdempotencia());
        } catch (RuntimeException erro) {
            registrarFalha(reserva, erro);
        }
    }

    // ===== BLOCO 4: descobre_id (mesma chave devolve o mesmo pedido) =====
    private Optional<Long> descobrirPedidoEstoque(ReservaEstoque reserva) {
        if (reserva.getPedidoEstoqueId() != null) {
            return Optional.of(reserva.getPedidoEstoqueId());
        }
        List<ItemEstoque> itens = List.of(json.readValue(reserva.getItens(), ItemEstoque[].class));
        try {
            PedidoEstoque pedido = estoque.criarPedido(reserva.getChaveIdempotencia(), itens);
            repository.vincularPedidoEstoque(reserva.getId(), pedido.id());
            return Optional.of(pedido.id());
        } catch (ApiException erro) {
            if (erro.getStatus() == HttpStatus.UNPROCESSABLE_ENTITY) {
                return Optional.empty();
            }
            throw erro;
        }
    }

    // ===== BLOCO 5: registra_falha (espera 10 s, 20 s, até 5 min) =====
    private void registrarFalha(ReservaEstoque reserva, RuntimeException erro) {
        int tentativa = reserva.getTentativas() + 1;
        repository.registrarFalha(reserva.getId(), segundosDeEspera(tentativa), erro.toString());
        if (tentativa >= TENTATIVAS_ATE_ALERTAR) {
            log.error("Reserva {} ainda presa depois de {} tentativas", reserva.getChaveIdempotencia(), tentativa, erro);
        } else {
            log.warn("Tentativa {} de desfazer a reserva {} falhou", tentativa, reserva.getChaveIdempotencia());
        }
    }

    private long segundosDeEspera(int tentativa) {
        int dobras = Math.min(tentativa - 1, 5);
        return Math.min(ESPERA_INICIAL_SEGUNDOS << dobras, ESPERA_MAXIMA_SEGUNDOS);
    }
}