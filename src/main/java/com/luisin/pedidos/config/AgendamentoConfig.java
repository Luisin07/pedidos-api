package com.luisin.pedidos.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

// ===== BLOCO 1: liga_os_jobs (testes desligam com jobs.habilitados=false) =====
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "jobs.habilitados", havingValue = "true", matchIfMissing = true)
public class AgendamentoConfig {
}