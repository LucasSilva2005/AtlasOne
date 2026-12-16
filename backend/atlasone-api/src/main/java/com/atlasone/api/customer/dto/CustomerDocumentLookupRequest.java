package com.atlasone.api.customer.dto;

/**
 * Busca de cliente por CPF/CNPJ (com ou sem máscara). O documento vai no corpo da
 * requisição, e não na URL, para não ficar registrado em logs de acesso.
 */
public record CustomerDocumentLookupRequest(
        String document
) {
}
