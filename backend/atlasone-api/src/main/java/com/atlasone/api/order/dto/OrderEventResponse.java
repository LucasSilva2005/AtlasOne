package com.atlasone.api.order.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Evento do histórico do pedido, com apenas as informações necessárias para exibição.
 */
public record OrderEventResponse(
        UUID id,
        String eventType,
        String title,
        String description,
        Instant occurredAt,
        PerformedBy performedBy,
        String statusFrom,
        String statusTo,
        Map<String, Object> changes
) {

    /** Responsável pela alteração: id e, quando disponível na mesma organização, o nome. */
    public record PerformedBy(UUID userId, String name) {
    }
}
