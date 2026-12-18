package com.atlasone.api.auth.service;

import com.atlasone.api.user.entity.AppUser;

/**
 * Resultado da tentativa de renovar a sessão.
 *
 * A recusa é devolvida como valor, e não como exceção, para que a transação termine com
 * commit: assim a revogação feita durante a recusa (token reutilizado, expirado ou de
 * conta inativa) fica gravada no banco. A exceção HTTP é lançada depois, fora da
 * transação, pelo AuthService.
 */
public sealed interface RefreshOutcome {

    record Rotated(AppUser user, String refreshToken) implements RefreshOutcome {
    }

    record Rejected(Reason reason) implements RefreshOutcome {
    }

    enum Reason {
        /** Nenhum token com esse hash. */
        UNKNOWN,
        /** Token já revogado: a família inteira foi revogada. */
        REUSED,
        /** Token vencido: ele foi revogado. */
        EXPIRED,
        /** Usuário ou organização inativos: a família foi revogada. */
        INACTIVE_ACCOUNT
    }
}
