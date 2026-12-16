package com.atlasone.api.order.domain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderStatusTest {

    @Test
    void permiteFluxoNormalDoPedido() {
        assertTrue(OrderStatus.PENDING.canTransitionTo(OrderStatus.PICKING));
        assertTrue(OrderStatus.PICKING.canTransitionTo(OrderStatus.READY));
    }

    @Test
    void permiteVoltarUmaEtapa() {
        assertTrue(OrderStatus.PICKING.canTransitionTo(OrderStatus.PENDING));
        assertTrue(OrderStatus.READY.canTransitionTo(OrderStatus.PICKING));
    }

    @Test
    void naoPermitePularEtapas() {
        assertFalse(OrderStatus.PENDING.canTransitionTo(OrderStatus.READY));
        assertFalse(OrderStatus.READY.canTransitionTo(OrderStatus.PENDING));
    }

    @Test
    void qualquerStatusAtivoPodeSerCancelado() {
        assertTrue(OrderStatus.PENDING.canTransitionTo(OrderStatus.CANCELLED));
        assertTrue(OrderStatus.PICKING.canTransitionTo(OrderStatus.CANCELLED));
        assertTrue(OrderStatus.READY.canTransitionTo(OrderStatus.CANCELLED));
    }

    @Test
    void pedidoCanceladoNaoMudaMaisDeStatus() {
        assertTrue(OrderStatus.CANCELLED.allowedTransitions().isEmpty());
    }

    @Test
    void converteCodigoIgnorandoMaiusculasEEspacos() {
        assertEquals(OrderStatus.READY, OrderStatus.fromCode("  READY "));
    }

    @Test
    void rejeitaCodigoInvalido() {
        assertThrows(IllegalArgumentException.class, () -> OrderStatus.fromCode("shipped"));
        assertThrows(IllegalArgumentException.class, () -> OrderStatus.fromCode(null));
    }
}
