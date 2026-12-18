package com.atlasone.api.auth.exception;

/**
 * Tentativas de login bloqueadas temporariamente pelo limitador. Vira HTTP 429.
 */
public class LoginRateLimitedException extends RuntimeException {

    public static final String MESSAGE =
            "Muitas tentativas de login. Aguarde alguns minutos e tente novamente.";

    private final long retryAfterSeconds;

    public LoginRateLimitedException(long retryAfterSeconds) {
        super(MESSAGE);
        this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
