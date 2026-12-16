package com.atlasone.api.delivery.repository;

import com.atlasone.api.delivery.entity.Delivery;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Consultas somente leitura sobre entregas, usadas para proteger pedidos com vínculos operacionais.
 */
public interface DeliveryRepository extends JpaRepository<Delivery, UUID> {

    @Query("""
            select d.status
            from Delivery d
            where d.organizationId = :organizationId
              and d.orderId = :orderId
            """)
    List<String> findStatusesByOrder(
            @Param("organizationId") UUID organizationId,
            @Param("orderId") UUID orderId);

    /**
     * Pedidos (entre os informados) com pelo menos uma entrega não cancelada. Qualquer outro
     * status (available, accepted, in_route, delivered, failed) conta como vínculo ativo.
     */
    @Query("""
            select distinct d.orderId
            from Delivery d
            where d.organizationId = :organizationId
              and d.orderId in :orderIds
              and d.status <> 'cancelled'
            """)
    List<UUID> findOrderIdsWithActiveDeliveries(
            @Param("organizationId") UUID organizationId,
            @Param("orderIds") Collection<UUID> orderIds);

    /**
     * Quantidade distribuída por item do pedido. Soma todas as linhas de delivery_items,
     * inclusive de entregas canceladas, exatamente como o trigger check_delivery_item_quantity.
     * Cada linha: [order_item_id, soma das quantidades].
     */
    @Query(value = """
            select di.order_item_id, sum(di.quantity)
            from delivery_items di
            where di.organization_id = :organizationId
              and di.order_id = :orderId
            group by di.order_item_id
            """, nativeQuery = true)
    List<Object[]> sumAllocatedQuantitiesByOrder(
            @Param("organizationId") UUID organizationId,
            @Param("orderId") UUID orderId);
}
