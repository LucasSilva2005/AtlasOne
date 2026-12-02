package com.atlasone.api.order.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderResponse(
        UUID id,
        UUID customerId,
        String source,
        String externalOrderId,
        String orderNumber,
        String status,

        String currency,
        BigDecimal subtotal,
        BigDecimal shippingCost,
        BigDecimal discount,
        BigDecimal total,

        Instant placedAt,

        String recipientName,
        String recipientPhone,
        String recipientEmail,

        String postalCode,
        String street,
        String addressNumber,
        String complement,
        String neighborhood,
        String city,
        String state,
        String countryCode,

        String notes,

        List<OrderItemResponse> items,

        Instant createdAt,
        Instant updatedAt
) {
}