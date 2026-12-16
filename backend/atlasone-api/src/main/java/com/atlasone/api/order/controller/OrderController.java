package com.atlasone.api.order.controller;

import com.atlasone.api.common.security.AuthenticatedUser;
import com.atlasone.api.order.dto.OrderEventResponse;
import com.atlasone.api.order.dto.OrderRequest;
import com.atlasone.api.order.dto.OrderResponse;
import com.atlasone.api.order.dto.OrderStatusUpdateRequest;
import com.atlasone.api.order.service.OrderService;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * Pedidos da organização: restrito a administradores e operadores (leitura e escrita).
 * Motoristas receberão os dados necessários pelos endpoints de entregas e rotas.
 */
@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @GetMapping
    public List<OrderResponse> findAll(@AuthenticationPrincipal Jwt jwt) {
        return orderService.findAll(AuthenticatedUser.from(jwt));
    }

    @GetMapping("/{id}")
    public OrderResponse findById(
            @PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt) {
        return orderService.findById(AuthenticatedUser.from(jwt), id);
    }

    @GetMapping("/{id}/events")
    public List<OrderEventResponse> findEvents(
            @PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt) {
        return orderService.findEvents(AuthenticatedUser.from(jwt), id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OrderResponse create(
            @RequestBody OrderRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return orderService.create(AuthenticatedUser.from(jwt), request);
    }

    @PutMapping("/{id}")
    public OrderResponse update(
            @PathVariable UUID id,
            @RequestBody OrderRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return orderService.update(AuthenticatedUser.from(jwt), id, request);
    }

    @PatchMapping("/{id}/status")
    public OrderResponse updateStatus(
            @PathVariable UUID id,
            @RequestBody OrderStatusUpdateRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return orderService.updateStatus(AuthenticatedUser.from(jwt), id, request);
    }
}
