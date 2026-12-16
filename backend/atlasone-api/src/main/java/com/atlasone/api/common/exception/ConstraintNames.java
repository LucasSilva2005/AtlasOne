package com.atlasone.api.common.exception;

import org.hibernate.exception.ConstraintViolationException;

import java.util.Locale;

/** Extrai o nome da restrição do banco a partir de uma exceção de integridade. */
final class ConstraintNames {

    private ConstraintNames() {
    }

    static String find(Throwable exception) {
        for (Throwable current = exception; current != null; current = current.getCause()) {
            if (current instanceof ConstraintViolationException violation
                    && violation.getConstraintName() != null) {
                return violation.getConstraintName().toLowerCase(Locale.ROOT);
            }

            if (current.getCause() == current) {
                break;
            }
        }

        return null;
    }

    static boolean is(Throwable exception, String constraintName) {
        String found = find(exception);
        return found != null && found.contains(constraintName);
    }
}
