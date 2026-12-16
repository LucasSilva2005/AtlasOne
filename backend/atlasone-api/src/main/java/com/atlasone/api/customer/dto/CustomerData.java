package com.atlasone.api.customer.dto;

/**
 * Dados do cliente enviados junto com o pedido. São gravados na mesma transação do pedido.
 */
public record CustomerData(
        String name,
        String document,
        String phone,
        String email
) {
}
