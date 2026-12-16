package com.atlasone.api.customer.controller;

import com.atlasone.api.common.security.AuthenticatedUser;
import com.atlasone.api.customer.dto.CustomerDocumentLookupRequest;
import com.atlasone.api.customer.dto.CustomerLookupResponse;
import com.atlasone.api.customer.dto.CustomerRequest;
import com.atlasone.api.customer.entity.Customer;
import com.atlasone.api.customer.service.CustomerService;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * Cadastro de clientes: restrito a administradores e operadores. Cadastro e edição recebem
 * DTOs (CustomerRequest): id, organização, status e datas nunca vêm do corpo da requisição.
 * Motoristas recebem dados de clientes apenas pelos endpoints operacionais de entrega.
 */
@RestController
@RequestMapping("/api/v1/customers")
public class CustomerController {

    private final CustomerService customerService;

    public CustomerController(CustomerService customerService) {
        this.customerService = customerService;
    }

    @GetMapping
    public List<Customer> findAll(@AuthenticationPrincipal Jwt jwt) {
        return customerService.findAll(AuthenticatedUser.from(jwt));
    }

    /**
     * Busca por CPF/CNPJ (com ou sem máscara) para o formulário de pedido. O documento vai no
     * corpo ({"document": "..."}), e não na URL, para não ficar registrado em logs de acesso.
     * Não altera nada.
     */
    @PostMapping("/by-document")
    public CustomerLookupResponse findByDocument(
            @RequestBody(required = false) CustomerDocumentLookupRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return customerService.findByDocument(
                AuthenticatedUser.from(jwt),
                request == null ? null : request.document());
    }

    @GetMapping("/{id}")
    public Customer findById(
            @PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt) {
        return customerService.findById(AuthenticatedUser.from(jwt), id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Customer create(
            @RequestBody CustomerRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return customerService.create(AuthenticatedUser.from(jwt), request);
    }

    @PutMapping("/{id}")
    public Customer update(
            @PathVariable UUID id,
            @RequestBody CustomerRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return customerService.update(AuthenticatedUser.from(jwt), id, request);
    }
}
