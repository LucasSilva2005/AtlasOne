package com.atlasone.api.order.domain;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;

public enum OrderStatus {

    PENDING("pending", "Recebido"),
    PICKING("picking", "Em separação"),
    READY("ready", "Pronto para envio"),
    CANCELLED("cancelled", "Cancelado");

    private final String code;
    private final String label;

    OrderStatus(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String code() {
        return code;
    }

    public String label() {
        return label;
    }

    public Set<OrderStatus> allowedTransitions() {
        return switch (this) {
            case PENDING -> Set.of(PICKING, CANCELLED);
            case PICKING -> Set.of(READY, PENDING, CANCELLED);
            case READY -> Set.of(PICKING, CANCELLED);
            case CANCELLED -> Set.of();
        };
    }

    public boolean canTransitionTo(OrderStatus target) {
        return allowedTransitions().contains(target);
    }

    /** Volta de etapa no fluxo operacional (ex.: Pronto para envio -> Em separação). */
    public boolean isStepBackTo(OrderStatus target) {
        return target != CANCELLED
                && this != CANCELLED
                && target.ordinal() < this.ordinal();
    }

    public static OrderStatus fromCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("Status do pedido não informado.");
        }

        String normalized = code.trim().toLowerCase(Locale.ROOT);

        return Arrays.stream(values())
                .filter(status -> status.code.equals(normalized))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Status de pedido inválido: " + code));
    }
}
