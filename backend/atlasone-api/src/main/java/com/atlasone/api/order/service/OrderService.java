package com.atlasone.api.order.service;

import com.atlasone.api.common.exception.ResourceNotFoundException;
import com.atlasone.api.customer.entity.Customer;
import com.atlasone.api.customer.repository.CustomerRepository;
import com.atlasone.api.order.dto.OrderItemRequest;
import com.atlasone.api.order.dto.OrderItemResponse;
import com.atlasone.api.order.dto.OrderRequest;
import com.atlasone.api.order.dto.OrderResponse;
import com.atlasone.api.order.entity.Order;
import com.atlasone.api.order.entity.OrderEvent;
import com.atlasone.api.order.entity.OrderItem;
import com.atlasone.api.order.repository.OrderEventRepository;
import com.atlasone.api.order.repository.OrderItemRepository;
import com.atlasone.api.order.repository.OrderRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Transactional
public class OrderService {

    private static final String DEFAULT_SOURCE = "manual";

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderEventRepository orderEventRepository;
    private final CustomerRepository customerRepository;

    public OrderService(
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            OrderEventRepository orderEventRepository,
            CustomerRepository customerRepository) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.orderEventRepository = orderEventRepository;
        this.customerRepository = customerRepository;
    }

    @Transactional(readOnly = true)
    public List<OrderResponse> findAll(UUID organizationId) {
        List<Order> orders = orderRepository
                .findAllByOrganizationIdOrderByCreatedAtDesc(organizationId);

        if (orders.isEmpty()) {
            return List.of();
        }

        List<UUID> orderIds = orders.stream().map(Order::getId).toList();

        Map<UUID, List<OrderItem>> itemsByOrder = orderItemRepository
                .findAllByOrganizationIdAndOrderIdInOrderByPositionAsc(
                        organizationId,
                        orderIds)
                .stream()
                .collect(Collectors.groupingBy(OrderItem::getOrderId));

        return orders.stream()
                .map(order -> toResponse(
                        order,
                        itemsByOrder.getOrDefault(order.getId(), List.of())))
                .toList();
    }

    @Transactional(readOnly = true)
    public OrderResponse findById(UUID organizationId, UUID orderId) {
        Order order = getOrder(organizationId, orderId);

        return toResponse(order, findItems(organizationId, orderId));
    }

    public OrderResponse create(UUID organizationId, OrderRequest request) {
        validate(request);

        Order order = new Order();
        order.setOrganizationId(organizationId);
        order.setCustomerId(resolveCustomerId(organizationId, request));
        order.setSource(normalizeSource(request.source()));
        order.setExternalOrderId(blankToNull(request.externalOrderId()));

        ensureExternalIdIsUnique(organizationId, order, null);

        applyRequest(order, request);

        List<OrderItem> items = buildItems(organizationId, request.items());
        applyTotals(order, items);

        Order saved = orderRepository.save(order);

        items.forEach(item -> item.setOrderId(saved.getId()));
        List<OrderItem> savedItems = orderItemRepository.saveAll(items);

        registerEvent(saved, "order_created", "Pedido criado");

        return toResponse(saved, savedItems);
    }

    public OrderResponse update(
            UUID organizationId,
            UUID orderId,
            OrderRequest request) {

        validate(request);

        Order order = getOrder(organizationId, orderId);

        order.setCustomerId(resolveCustomerId(organizationId, request));
        order.setSource(normalizeSource(request.source()));
        order.setExternalOrderId(blankToNull(request.externalOrderId()));

        ensureExternalIdIsUnique(organizationId, order, orderId);

        applyRequest(order, request);

        orderItemRepository.deleteAllByOrganizationIdAndOrderId(
                organizationId,
                orderId);
        orderItemRepository.flush();

        List<OrderItem> items = buildItems(organizationId, request.items());
        items.forEach(item -> item.setOrderId(orderId));
        applyTotals(order, items);

        Order saved = orderRepository.save(order);
        List<OrderItem> savedItems = orderItemRepository.saveAll(items);

        registerEvent(saved, "order_updated", "Pedido atualizado");

        return toResponse(saved, savedItems);
    }

    private Order getOrder(UUID organizationId, UUID orderId) {
        return orderRepository
                .findByOrganizationIdAndId(organizationId, orderId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Pedido não encontrado."));
    }

    private List<OrderItem> findItems(UUID organizationId, UUID orderId) {
        return orderItemRepository
                .findAllByOrganizationIdAndOrderIdOrderByPositionAsc(
                        organizationId,
                        orderId);
    }

    private void validate(OrderRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Dados do pedido não informados.");
        }

        if (request.items() == null || request.items().isEmpty()) {
            throw new IllegalArgumentException(
                    "O pedido deve conter pelo menos um item.");
        }

        requireNonNegative(request.shippingCost(), "O frete não pode ser negativo.");
        requireNonNegative(request.discount(), "O desconto não pode ser negativo.");

        for (OrderItemRequest item : request.items()) {
            if (item == null || item.productName() == null || item.productName().isBlank()) {
                throw new IllegalArgumentException(
                        "Todos os itens devem ter o nome do produto.");
            }

            if (item.quantity() == null || item.quantity().signum() <= 0) {
                throw new IllegalArgumentException(
                        "A quantidade dos itens deve ser maior que zero.");
            }

            requireNonNegative(item.unitPrice(), "O preço unitário não pode ser negativo.");
            requireNonNegative(item.discount(), "O desconto do item não pode ser negativo.");
        }
    }

    private UUID resolveCustomerId(UUID organizationId, OrderRequest request) {
        if (request.customerId() != null) {
            return customerRepository
                    .findByOrganizationIdAndId(organizationId, request.customerId())
                    .map(Customer::getId)
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Cliente não encontrado."));
        }

        String document = request.customerDocument() == null
                ? null
                : request.customerDocument().replaceAll("[^0-9]", "");

        if (document == null || document.isBlank()) {
            throw new IllegalArgumentException(
                    "Informe o cliente ou o documento do cliente.");
        }

        return customerRepository
                .findByOrganizationIdAndDocument(organizationId, document)
                .map(Customer::getId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Cliente não encontrado para o documento informado."));
    }

    private void ensureExternalIdIsUnique(
            UUID organizationId,
            Order order,
            UUID currentOrderId) {

        if (order.getExternalOrderId() == null) {
            return;
        }

        orderRepository
                .findByOrganizationIdAndSourceAndExternalOrderId(
                        organizationId,
                        order.getSource(),
                        order.getExternalOrderId())
                .filter(existing -> !existing.getId().equals(currentOrderId))
                .ifPresent(existing -> {
                    throw new IllegalArgumentException(
                            "Já existe um pedido com este identificador externo.");
                });
    }

    private void applyRequest(Order order, OrderRequest request) {
        order.setOrderNumber(blankToNull(request.orderNumber()));
        order.setPlacedAt(request.placedAt());

        order.setRecipientName(blankToNull(request.recipientName()));
        order.setRecipientPhone(blankToNull(request.recipientPhone()));
        order.setRecipientEmail(blankToNull(request.recipientEmail()));

        order.setPostalCode(blankToNull(request.postalCode()));
        order.setStreet(blankToNull(request.street()));
        order.setAddressNumber(blankToNull(request.addressNumber()));
        order.setComplement(blankToNull(request.complement()));
        order.setNeighborhood(blankToNull(request.neighborhood()));
        order.setCity(blankToNull(request.city()));
        order.setState(blankToNull(request.state()));
        order.setCountryCode(request.countryCode() == null || request.countryCode().isBlank()
                ? "BR"
                : request.countryCode().trim().toUpperCase());

        order.setNotes(blankToNull(request.notes()));

        order.setShippingCost(money(request.shippingCost()));
        order.setDiscount(money(request.discount()));
    }

    private List<OrderItem> buildItems(
            UUID organizationId,
            List<OrderItemRequest> requests) {

        List<OrderItem> items = new ArrayList<>();
        int position = 1;

        for (OrderItemRequest request : requests) {
            OrderItem item = new OrderItem();
            item.setOrganizationId(organizationId);
            item.setSku(blankToNull(request.sku()));
            item.setProductName(request.productName().trim());
            item.setDescription(blankToNull(request.description()));
            item.setQuantity(request.quantity());
            item.setUnit(blankToNull(request.unit()));
            item.setUnitPrice(money(request.unitPrice()));
            item.setDiscount(money(request.discount()));
            item.setPosition(position++);

            BigDecimal gross = item.getUnitPrice()
                    .multiply(item.getQuantity())
                    .setScale(2, RoundingMode.HALF_UP);

            BigDecimal itemTotal = gross.subtract(item.getDiscount());

            if (itemTotal.signum() < 0) {
                throw new IllegalArgumentException(
                        "O desconto do item não pode ser maior que o seu valor.");
            }

            item.setTotal(itemTotal);
            items.add(item);
        }

        return items;
    }

    private void applyTotals(Order order, List<OrderItem> items) {
        BigDecimal subtotal = items.stream()
                .map(OrderItem::getTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal total = subtotal
                .add(order.getShippingCost())
                .subtract(order.getDiscount());

        if (total.signum() < 0) {
            throw new IllegalArgumentException(
                    "O desconto não pode ser maior que o valor do pedido.");
        }

        order.setSubtotal(subtotal);
        order.setTotal(total);
    }

    private void registerEvent(Order order, String type, String title) {
        OrderEvent event = new OrderEvent();
        event.setOrganizationId(order.getOrganizationId());
        event.setOrderId(order.getId());
        event.setEventType(type);
        event.setTitle(title);
        event.setSource(DEFAULT_SOURCE);

        orderEventRepository.save(event);
    }

    private OrderResponse toResponse(Order order, List<OrderItem> items) {
        List<OrderItemResponse> itemResponses = items.stream()
                .map(item -> new OrderItemResponse(
                        item.getId(),
                        item.getSku(),
                        item.getProductName(),
                        item.getDescription(),
                        item.getQuantity(),
                        item.getUnit(),
                        item.getUnitPrice(),
                        item.getDiscount(),
                        item.getTotal(),
                        item.getPosition()))
                .toList();

        return new OrderResponse(
                order.getId(),
                order.getCustomerId(),
                order.getSource(),
                order.getExternalOrderId(),
                order.getOrderNumber(),
                order.getStatus(),
                order.getCurrency(),
                order.getSubtotal(),
                order.getShippingCost(),
                order.getDiscount(),
                order.getTotal(),
                order.getPlacedAt(),
                order.getRecipientName(),
                order.getRecipientPhone(),
                order.getRecipientEmail(),
                order.getPostalCode(),
                order.getStreet(),
                order.getAddressNumber(),
                order.getComplement(),
                order.getNeighborhood(),
                order.getCity(),
                order.getState(),
                order.getCountryCode(),
                order.getNotes(),
                itemResponses,
                order.getCreatedAt(),
                order.getUpdatedAt());
    }

    private static void requireNonNegative(BigDecimal value, String message) {
        if (value != null && value.signum() < 0) {
            throw new IllegalArgumentException(message);
        }
    }

    private static BigDecimal money(BigDecimal value) {
        return value == null
                ? BigDecimal.ZERO.setScale(2)
                : value.setScale(2, RoundingMode.HALF_UP);
    }

    private static String normalizeSource(String source) {
        return source == null || source.isBlank()
                ? DEFAULT_SOURCE
                : source.trim().toLowerCase();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
