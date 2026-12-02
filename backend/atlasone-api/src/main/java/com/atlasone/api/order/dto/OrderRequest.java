package com.atlasone.api.order.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderRequest(
        UUID customerId,
        String customerDocument,

        String source,
        String externalOrderId,
        String orderNumber,

        BigDecimal shippingCost,
        BigDecimal discount,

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

        List<OrderItemRequest> items
) {
}