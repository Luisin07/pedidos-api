package com.luisin.pedidos.service;

import com.luisin.pedidos.domain.OutboxEvento;
import com.luisin.pedidos.domain.Pedido;
import com.luisin.pedidos.repository.OutboxEventoRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Service
public class OutboxService {

    // ===== BLOCO 1: dependencias =====
    private static final ZoneId FUSO_DA_LOJA = ZoneId.of("America/Sao_Paulo");

    private final OutboxEventoRepository repository;
    private final ObjectMapper json;

    public OutboxService(OutboxEventoRepository repository, ObjectMapper json) {
        this.repository = repository;
        this.json = json;
    }

    // ===== BLOCO 2: formato_do_evento (o que vai para a fila) =====
    record EventoPedido(
            UUID eventId,
            OutboxEvento.Tipo tipo,
            Long pedidoId,
            BigDecimal total,
            LocalDate dataPedido,
            OffsetDateTime ocorridoEm) {
    }

    // ===== BLOCO 3: registra_evento (exige transação já aberta) =====
    @Transactional(propagation = Propagation.MANDATORY)
    public void registrar(OutboxEvento.Tipo tipo, Pedido pedido) {
        UUID eventId = UUID.randomUUID();
        OffsetDateTime agora = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        LocalDate dataPedido = pedido.getCriadoEm().atZoneSameInstant(FUSO_DA_LOJA).toLocalDate();

        EventoPedido evento = new EventoPedido(
                eventId, tipo, pedido.getId(), pedido.getTotal(), dataPedido, agora);

        repository.save(new OutboxEvento(
                eventId, tipo, pedido.getId(), json.writeValueAsString(evento), agora));
    }
}