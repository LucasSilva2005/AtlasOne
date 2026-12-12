package com.atlasone.api.order.controller;

import com.atlasone.api.order.dto.OrderRequest;
import com.atlasone.api.order.dto.OrderResponse;
import com.atlasone.api.order.service.OrderService;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @GetMapping
    public List<OrderResponse> findAll(@AuthenticationPrincipal Jwt jwt) {
        return orderService.findAll(getOrganizationId(jwt));
    }

    @GetMapping("/{id}")
    public OrderResponse findById(
            @PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt) {
        return orderService.findById(getOrganizationId(jwt), id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OrderResponse create(
            @RequestBody OrderRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return orderService.create(getOrganizationId(jwt), request);
    }

    @PutMapping("/{id}")
    public OrderResponse update(
            @PathVariable UUID id,
            @RequestBody OrderRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return orderService.update(getOrganizationId(jwt), id, request);
    }

    private UUID getOrganizationId(Jwt jwt) {
        String organizationId = jwt.getClaimAsString("organization_id");

        if (organizationId == null || organizationId.isBlank()) {
            throw new IllegalArgumentException(
                    "Organização não encontrada no token.");
        }

        return UUID.fromString(organizationId);
    }
}
