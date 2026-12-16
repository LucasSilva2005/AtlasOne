package com.atlasone.api.delivery.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Situação das entregas de um pedido, no formato necessário para as regras do pedido.
 */
public record OrderDeliverySummary(
        List<String> deliveryStatuses,
        Map<UUID, BigDecimal> allocatedQuantityByItem
) {

    /** Entregas que já saíram ou terminaram: impedem o cancelamento do pedido. */
    private static final Set<String> IN_ROUTE_OR_FINISHED = Set.of("in_route", "delivered");

    public static OrderDeliverySummary empty() {
        return new OrderDeliverySummary(List.of(), Map.of());
    }

    /** Qualquer entrega que não esteja cancelada. */
    public boolean hasActiveDeliveries() {
        return deliveryStatuses.stream().anyMatch(status -> !"cancelled".equals(status));
    }

    public boolean hasInRouteOrFinishedDeliveries() {
        return deliveryStatuses.stream().anyMatch(IN_ROUTE_OR_FINISHED::contains);
    }

    public BigDecimal allocatedQuantity(UUID orderItemId) {
        return allocatedQuantityByItem.getOrDefault(orderItemId, BigDecimal.ZERO);
    }

    public boolean isAllocated(UUID orderItemId) {
        return allocatedQuantity(orderItemId).signum() > 0;
    }
}
