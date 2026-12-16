package com.atlasone.api.order.repository;

import com.atlasone.api.order.entity.Order;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID> {

    List<Order> findAllByOrganizationIdOrderByCreatedAtDesc(UUID organizationId);

    Optional<Order> findByOrganizationIdAndId(UUID organizationId, UUID id);

    /**
     * Carrega o pedido com SELECT ... FOR UPDATE. Operações de escrita concorrentes
     * sobre o mesmo pedido aguardam a transação atual terminar e então leem o
     * estado já confirmado, evitando que uma sobrescreva a outra.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.organizationId = :organizationId and o.id = :id")
    Optional<Order> findForUpdate(
            @Param("organizationId") UUID organizationId,
            @Param("id") UUID id);

    Optional<Order> findByOrganizationIdAndSourceAndExternalOrderId(
            UUID organizationId,
            String source,
            String externalOrderId);
}
