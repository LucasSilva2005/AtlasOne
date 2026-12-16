package com.atlasone.api.common.security;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Usuário autenticado extraído do token JWT: quem é, de qual organização e com qual perfil.
 */
public record AuthenticatedUser(
        UUID userId,
        UUID organizationId,
        String role
) {

    /** Perfis administrativos (painel): gerenciam pedidos e clientes. */
    private static final Set<String> BACK_OFFICE_ROLES = Set.of("admin", "operator");

    /**
     * Lê o usuário do token. Sem token ou sem "sub" válido: 401 (não há usuário identificado).
     * Sem "organization_id" válido: 403 (usuário identificado, mas sem acesso a uma organização).
     */
    public static AuthenticatedUser from(Jwt jwt) {
        if (jwt == null) {
            throw new InsufficientAuthenticationException("Usuário não autenticado.");
        }

        UUID userId = parseUuid(jwt.getSubject());

        if (userId == null) {
            throw new BadCredentialsException("Usuário não encontrado no token.");
        }

        UUID organizationId = parseUuid(jwt.getClaimAsString("organization_id"));

        if (organizationId == null) {
            throw new AccessDeniedException("Organização não encontrada no token.");
        }

        String role = jwt.getClaimAsString("role");

        return new AuthenticatedUser(
                userId,
                organizationId,
                role == null ? null : role.toLowerCase(Locale.ROOT));
    }

    /** Somente administradores e operadores podem consultar, criar, editar ou alterar o status de pedidos. */
    public boolean canManageOrders() {
        return isBackOffice();
    }

    /** Somente administradores e operadores podem consultar ou gerenciar clientes. */
    public boolean canManageCustomers() {
        return isBackOffice();
    }

    private boolean isBackOffice() {
        return role != null && BACK_OFFICE_ROLES.contains(role);
    }

    private static UUID parseUuid(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
