package com.atlasone.api.common.document;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * CPF e CNPJ, incluindo o CNPJ alfanumérico.
 *
 * <p>Normalização: remove apenas os separadores usados nas máscaras (ponto, hífen, barra e
 * espaços) e converte letras para maiúsculas. Nenhum outro caractere é removido: se sobrar
 * algo inválido, o documento é recusado.</p>
 *
 * <p>Formatos aceitos após a normalização:</p>
 * <ul>
 *   <li>CPF: 11 dígitos, com dígitos verificadores válidos;</li>
 *   <li>CNPJ: 12 caracteres alfanuméricos (A-Z, 0-9) seguidos de 2 dígitos verificadores.
 *   O cálculo usa o valor de cada caractere como (código ASCII − 48), o que mantém o
 *   resultado do CNPJ numérico tradicional.</li>
 * </ul>
 */
public final class TaxDocuments {

    public enum Type { CPF, CNPJ }

    /** Documento normalizado e validado. */
    public record TaxDocument(Type type, String value) {
    }

    private static final Pattern SEPARATORS = Pattern.compile("[.\\-/\\s]");
    private static final Pattern CPF_FORMAT = Pattern.compile("\\d{11}");
    private static final Pattern CNPJ_FORMAT = Pattern.compile("[A-Z0-9]{12}\\d{2}");

    private static final int[] CNPJ_FIRST_WEIGHTS = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
    private static final int[] CNPJ_SECOND_WEIGHTS = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};

    private TaxDocuments() {
    }

    // ------------------------------------------------------------------
    // Normalização
    // ------------------------------------------------------------------

    /** Remove a máscara do CPF. Não valida: use {@link #isValidCpf}. */
    public static String normalizeCpf(String value) {
        return value == null ? null : SEPARATORS.matcher(value).replaceAll("");
    }

    /** Remove a máscara do CNPJ e converte letras para maiúsculas. Não valida: use {@link #isValidCnpj}. */
    public static String normalizeCnpj(String value) {
        return value == null ? null : SEPARATORS.matcher(value).replaceAll("").toUpperCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------
    // Validação de formato e dígitos verificadores
    // ------------------------------------------------------------------

    public static boolean hasCpfFormat(String normalized) {
        return normalized != null && CPF_FORMAT.matcher(normalized).matches();
    }

    public static boolean hasCnpjFormat(String normalized) {
        return normalized != null && CNPJ_FORMAT.matcher(normalized).matches();
    }

    public static boolean isValidCpf(String normalized) {
        if (!hasCpfFormat(normalized) || allSameCharacter(normalized)) {
            return false;
        }

        int first = cpfCheckDigit(normalized, 9);
        int second = cpfCheckDigit(normalized, 10);

        return first == normalized.charAt(9) - '0' && second == normalized.charAt(10) - '0';
    }

    public static boolean isValidCnpj(String normalized) {
        if (!hasCnpjFormat(normalized) || allSameCharacter(normalized)) {
            return false;
        }

        int first = cnpjCheckDigit(normalized, CNPJ_FIRST_WEIGHTS);
        int second = cnpjCheckDigit(normalized, CNPJ_SECOND_WEIGHTS);

        return first == normalized.charAt(12) - '0' && second == normalized.charAt(13) - '0';
    }

    // ------------------------------------------------------------------
    // Uso geral
    // ------------------------------------------------------------------

    /**
     * Normaliza e valida um CPF ou CNPJ informado com ou sem máscara.
     * Retorna null para valor vazio.
     *
     * @throws IllegalArgumentException se não for um CPF nem um CNPJ válido
     */
    public static TaxDocument parse(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        String cpf = normalizeCpf(value);

        if (hasCpfFormat(cpf)) {
            if (!isValidCpf(cpf)) {
                throw new IllegalArgumentException("CPF inválido.");
            }

            return new TaxDocument(Type.CPF, cpf);
        }

        String cnpj = normalizeCnpj(value);

        if (hasCnpjFormat(cnpj)) {
            if (!isValidCnpj(cnpj)) {
                throw new IllegalArgumentException("CNPJ inválido.");
            }

            return new TaxDocument(Type.CNPJ, cnpj);
        }

        throw new IllegalArgumentException(
                "Documento inválido. Informe um CPF (11 dígitos) ou um CNPJ (14 caracteres).");
    }

    /** Valor normalizado e validado, ou null para valor vazio. */
    public static String normalize(String value) {
        TaxDocument document = parse(value);
        return document == null ? null : document.value();
    }

    // ------------------------------------------------------------------
    // Cálculos
    // ------------------------------------------------------------------

    private static int cpfCheckDigit(String cpf, int length) {
        int sum = 0;

        for (int index = 0; index < length; index++) {
            sum += (cpf.charAt(index) - '0') * (length + 1 - index);
        }

        int remainder = sum % 11;
        return remainder < 2 ? 0 : 11 - remainder;
    }

    private static int cnpjCheckDigit(String cnpj, int[] weights) {
        int sum = 0;

        for (int index = 0; index < weights.length; index++) {
            sum += (cnpj.charAt(index) - '0') * weights[index];
        }

        int remainder = sum % 11;
        return remainder < 2 ? 0 : 11 - remainder;
    }

    private static boolean allSameCharacter(String value) {
        return value.chars().distinct().count() == 1;
    }
}
