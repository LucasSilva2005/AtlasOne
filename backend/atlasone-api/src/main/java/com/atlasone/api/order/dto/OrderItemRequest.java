package com.atlasone.api.order.dto;

import java.math.BigDecimal;

public record OrderItemRequest(
        String sku,
        String productName,
        String description,
        BigDecimal quantity,
        String unit,
        BigDecimal unitPrice,
        BigDecimal discount,
        Integer position
) {
}