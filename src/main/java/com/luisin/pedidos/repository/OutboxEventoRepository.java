package com.luisin.pedidos.repository;

import com.luisin.pedidos.domain.OutboxEvento;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface OutboxEventoRepository extends JpaRepository<OutboxEvento, UUID> {
}