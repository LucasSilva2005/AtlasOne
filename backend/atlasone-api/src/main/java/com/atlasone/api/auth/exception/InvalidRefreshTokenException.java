package com.atlasone.api.auth.exception;

/**
 * Refresh token desconhecido, expirado ou de uma conta inativa. A mensagem é a mesma
 * em todos os casos para não revelar qual deles ocorreu.
 */
public class InvalidRefreshTokenException extends RuntimeException {

    public static final String MESSAGE = "Sessão inválida ou expirada. Faça login novamente.";

    public InvalidRefreshTokenException() {
        super(MESSAGE);
    }
}
