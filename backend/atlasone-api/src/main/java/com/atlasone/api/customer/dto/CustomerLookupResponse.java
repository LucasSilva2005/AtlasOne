package com.atlasone.api.customer.dto;

import java.util.UUID;

/**
 * Dados do cadastro mestre usados como referência no formulário de pedido (somente leitura).
 */
public record CustomerLookupResponse(
        UUID id,
        String name,
        String document,
        String phone,
        String email
) {
}
