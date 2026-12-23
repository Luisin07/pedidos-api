package com.luisin.pedidos.job;

import com.luisin.pedidos.domain.OutboxEvento;
import com.luisin.pedidos.repository.OutboxEventoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sns.SnsClient;

@Component
public class PublicadorOutbox {

    // ===== BLOCO 1: dependencias =====
    private static final Logger log = LoggerFactory.getLogger(PublicadorOutbox.class);
    private static final long ESPERA_MAXIMA_SEGUNDOS = 60;

    private final OutboxEventoRepository repository;
    private final SnsClient sns;
    private final String topico;

    public PublicadorOutbox(OutboxEventoRepository repository, SnsClient sns,
                            @Value("${aws.topico-pedidos}") String topico) {
        this.repository = repository;
        this.sns = sns;
        this.topico = topico;
    }

    // ===== BLOCO 2: publica_pendentes (falhou um, para e espera) =====
    @Scheduled(fixedDelayString = "${jobs.publicador.intervalo-ms:1000}")
    public void publicarPendentes() {
        for (OutboxEvento evento : repository.buscarPendentes()) {
            if (!enviar(evento)) {
                return;
            }
            repository.marcarPublicado(evento.getEventId());
        }
    }

    // ===== BLOCO 3: envia_ao_sns (fora de transação) =====
    private boolean enviar(OutboxEvento evento) {
        try {
            sns.publish(mensagem -> mensagem.topicArn(topico).message(evento.getPayload()));
            return true;
        } catch (RuntimeException erro) {
            int tentativa = evento.getTentativas() + 1;
            repository.registrarFalha(evento.getEventId(), segundosDeEspera(tentativa));
            log.warn("Tentativa {} de publicar o evento {} falhou: {}", tentativa, evento.getEventId(), erro.toString());
            return false;
        }
    }

    // ===== BLOCO 4: espera_crescente (1 s, 2 s, 4 s, até 60 s) =====
    private long segundosDeEspera(int tentativa) {
        int dobras = Math.min(tentativa - 1, 6);
        return Math.min(1L << dobras, ESPERA_MAXIMA_SEGUNDOS);
    }
}