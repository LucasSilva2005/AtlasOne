package com.atlasone.api.order.dto;

import com.atlasone.api.customer.dto.CustomerData;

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
        String recipientDocument,

        String postalCode,
        String street,
        String addressNumber,
        String complement,
        String neighborhood,
        String city,
        String state,
        String countryCode,

        String notes,

        List<OrderItemRequest> items,

        /*
         * Somente na criação: dados para cadastrar um cliente novo na mesma transação.
         * Se o documento já existir na organização, o pedido é associado ao cliente
         * existente e o cadastro dele não é alterado. Na edição, não é aceito.
         */
        CustomerData customer
) {
}