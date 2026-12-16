package com.atlasone.api.order.dto;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Item do pedido. Na edição, informe o id do item existente para atualizá-lo;
 * itens sem id são novos.
 */
public record OrderItemRequest(
        UUID id,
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
