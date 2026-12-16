package com.atlasone.api.order.dto;

public record OrderStatusUpdateRequest(
        String status,
        String reason
) {
}
