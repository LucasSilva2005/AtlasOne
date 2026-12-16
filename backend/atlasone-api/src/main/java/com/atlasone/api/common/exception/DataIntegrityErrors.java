package com.atlasone.api.common.exception;

import org.springframework.dao.DataIntegrityViolationException;

/** Traduz violações de integridade conhecidas em exceções de negócio. */
public final class DataIntegrityErrors {

    public static final String CUSTOMER_DOCUMENT_CONSTRAINT = "uq_customers_document";
    public static final String ORDER_EXTERNAL_ID_CONSTRAINT = "uq_orders_external_id";

    public static final String DUPLICATE_CUSTOMER_DOCUMENT_MESSAGE =
            "Já existe um cliente com este documento.";

    public static final String DUPLICATE_ORDER_EXTERNAL_ID_MESSAGE =
            "Já existe um pedido com este identificador externo.";

    private DataIntegrityErrors() {
    }

    public static boolean isDuplicateCustomerDocument(DataIntegrityViolationException exception) {
        return ConstraintNames.is(exception, CUSTOMER_DOCUMENT_CONSTRAINT);
    }

    public static boolean isDuplicateOrderExternalId(DataIntegrityViolationException exception) {
        return ConstraintNames.is(exception, ORDER_EXTERNAL_ID_CONSTRAINT);
    }
}
