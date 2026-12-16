package com.atlasone.api.common.exception;

/** Já existe um cliente com o mesmo CPF/CNPJ na organização. */
public class DuplicateDocumentException extends BusinessConflictException {

    public DuplicateDocumentException(String message) {
        super(message);
    }
}
