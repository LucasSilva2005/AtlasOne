package com.atlasone.api.customer.service;

import com.atlasone.api.customer.entity.Customer;

/**
 * Cliente que será associado a um pedido em criação, ainda sem nada gravado.
 * - existing != null: cliente já cadastrado com o mesmo documento; é associado sem alteração.
 * - existing == null: um novo cliente será cadastrado com os dados informados.
 */
public record CustomerResolution(
        Customer existing,
        String name,
        String document,
        String phone,
        String email
) {

    public boolean isNew() {
        return existing == null;
    }
}
