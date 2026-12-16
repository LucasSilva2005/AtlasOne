package com.atlasone.api.customer.dto;

/**
 * Dados aceitos no cadastro e na edição de um cliente. O id é gerado pelo servidor e a
 * organização vem sempre do usuário autenticado: o corpo da requisição não controla id,
 * organização, status nem datas (campos desconhecidos são ignorados).
 */
public record CustomerRequest(
        String name,
        String document,
        String phone,
        String email,
        String notes
) {
}
