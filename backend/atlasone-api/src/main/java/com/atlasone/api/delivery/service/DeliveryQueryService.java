package com.atlasone.api.delivery.service;

import com.atlasone.api.delivery.repository.DeliveryRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Leitura das entregas vinculadas a um pedido. Não altera entregas, aceites nem rotas.
 */
@Service
@Transactional(readOnly = true)
public class DeliveryQueryService {

    private final DeliveryRepository deliveryRepository;

    public DeliveryQueryService(DeliveryRepository deliveryRepository) {
        this.deliveryRepository = deliveryRepository;
    }

    public OrderDeliverySummary summarize(UUID organizationId, UUID orderId) {
        List<String> statuses = deliveryRepository.findStatusesByOrder(organizationId, orderId);

        Map<UUID, BigDecimal> allocated = new HashMap<>();

        for (Object[] row : deliveryRepository.sumAllocatedQuantitiesByOrder(organizationId, orderId)) {
            allocated.put(toUuid(row[0]), toBigDecimal(row[1]));
        }

        return new OrderDeliverySummary(List.copyOf(statuses), Map.copyOf(allocated));
    }

    /**
     * Pedidos, entre os informados, com pelo menos uma entrega não cancelada: nesses, só as
     * observações podem ser editadas. Usado para informar a tela antes da edição.
     */
    public Set<UUID> findOrdersWithActiveDeliveries(UUID organizationId, Collection<UUID> orderIds) {
        if (orderIds == null || orderIds.isEmpty()) {
            return Set.of();
        }

        return Set.copyOf(deliveryRepository.findOrderIdsWithActiveDeliveries(organizationId, orderIds));
    }

    private static UUID toUuid(Object value) {
        return value instanceof UUID uuid ? uuid : UUID.fromString(value.toString());
    }

    private static BigDecimal toBigDecimal(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }

        return value == null ? BigDecimal.ZERO : new BigDecimal(value.toString());
    }
}
