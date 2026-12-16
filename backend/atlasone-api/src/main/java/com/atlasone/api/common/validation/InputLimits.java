package com.atlasone.api.common.validation;

/**
 * Validação de campos de texto pelos limites das colunas (migrations V2, V4, V9 e V10),
 * para que dados inválidos recebam 400 com mensagem específica, em vez do erro genérico
 * do banco.
 */
public final class InputLimits {

    private InputLimits() {
    }

    /** Recusa texto acima do limite. Valor nulo é aceito. */
    public static void requireMaxLength(String value, int maxLength, String label) {
        if (value != null && value.length() > maxLength) {
            throw new IllegalArgumentException(
                    label + " deve ter no máximo " + maxLength + " caracteres.");
        }
    }

    /** Recusa texto ausente ou em branco (com a mensagem informada) e texto acima do limite. */
    public static void requireText(String value, int maxLength, String label, String missingMessage) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(missingMessage);
        }

        requireMaxLength(value, maxLength, label);
    }
}
