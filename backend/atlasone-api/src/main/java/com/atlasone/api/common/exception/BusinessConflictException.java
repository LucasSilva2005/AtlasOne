package com.atlasone.api.common.exception;

/**
 * Operação recusada pelo estado atual do registro (status, vínculos operacionais etc.).
 */
public class BusinessConflictException extends RuntimeException {

    public BusinessConflictException(String message) {
        super(message);
    }
}
