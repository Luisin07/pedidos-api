package com.luisin.pedidos.repository;

import com.luisin.pedidos.domain.Pedido;
import com.luisin.pedidos.domain.StatusPedido;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PedidoRepository extends JpaRepository<Pedido, Long> {

    // ===== BLOCO 1: consultas_pedido (itens carregados junto) =====
    @EntityGraph(attributePaths = "itens")
    Optional<Pedido> findComItensById(Long id);

    @EntityGraph(attributePaths = "itens")
    Optional<Pedido> findByChaveIdempotencia(String chaveIdempotencia);

    Page<Pedido> findByStatus(StatusPedido status, Pageable pageable);
}