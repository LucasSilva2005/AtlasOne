package com.atlasone.api.order.service;

import com.atlasone.api.common.document.TaxDocuments;
import com.atlasone.api.common.exception.BusinessConflictException;
import com.atlasone.api.common.exception.DataIntegrityErrors;
import com.atlasone.api.common.exception.ResourceNotFoundException;
import com.atlasone.api.common.security.AuthenticatedUser;
import com.atlasone.api.common.validation.InputLimits;
import com.atlasone.api.customer.entity.Customer;
import com.atlasone.api.customer.repository.CustomerRepository;
import com.atlasone.api.customer.service.CustomerResolution;
import com.atlasone.api.customer.service.CustomerService;
import com.atlasone.api.delivery.service.DeliveryQueryService;
import com.atlasone.api.delivery.service.OrderDeliverySummary;
import com.atlasone.api.order.domain.OrderStatus;
import com.atlasone.api.order.dto.OrderEventResponse;
import com.atlasone.api.order.dto.OrderItemRequest;
import com.atlasone.api.order.dto.OrderItemResponse;
import com.atlasone.api.order.dto.OrderRequest;
import com.atlasone.api.order.dto.OrderResponse;
import com.atlasone.api.order.dto.OrderStatusUpdateRequest;
import com.atlasone.api.order.entity.Order;
import com.atlasone.api.order.entity.OrderEvent;
import com.atlasone.api.order.entity.OrderItem;
import com.atlasone.api.order.repository.OrderEventRepository;
import com.atlasone.api.order.repository.OrderItemRepository;
import com.atlasone.api.order.repository.OrderRepository;
import com.atlasone.api.user.entity.AppUser;
import com.atlasone.api.user.repository.AppUserRepository;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional
public class OrderService {

    private static final String DEFAULT_SOURCE = "manual";

    private static final String MANAGER_ONLY_MESSAGE =
            "Somente administradores e operadores podem acessar pedidos.";

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderEventRepository orderEventRepository;
    private final CustomerRepository customerRepository;
    private final DeliveryQueryService deliveryQueryService;
    private final CustomerService customerService;
    private final AppUserRepository appUserRepository;

    public OrderService(
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            OrderEventRepository orderEventRepository,
            CustomerRepository customerRepository,
            DeliveryQueryService deliveryQueryService,
            CustomerService customerService,
            AppUserRepository appUserRepository) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.orderEventRepository = orderEventRepository;
        this.customerRepository = customerRepository;
        this.deliveryQueryService = deliveryQueryService;
        this.customerService = customerService;
        this.appUserRepository = appUserRepository;
    }

    // ------------------------------------------------------------------
    // Consultas
    // ------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<OrderResponse> findAll(AuthenticatedUser actor) {
        requireOrderManager(actor);

        UUID organizationId = actor.organizationId();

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

        Set<UUID> withActiveDeliveries =
                deliveryQueryService.findOrdersWithActiveDeliveries(organizationId, orderIds);

        return orders.stream()
                .map(order -> toResponse(
                        order,
                        itemsByOrder.getOrDefault(order.getId(), List.of()),
                        withActiveDeliveries.contains(order.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public OrderResponse findById(AuthenticatedUser actor, UUID orderId) {
        requireOrderManager(actor);

        UUID organizationId = actor.organizationId();

        Order order = getOrder(organizationId, orderId);

        return toResponse(
                order,
                findItems(organizationId, orderId),
                deliveryQueryService
                        .findOrdersWithActiveDeliveries(organizationId, List.of(orderId))
                        .contains(orderId));
    }

    @Transactional(readOnly = true)
    public List<OrderEventResponse> findEvents(AuthenticatedUser actor, UUID orderId) {
        requireOrderManager(actor);

        UUID organizationId = actor.organizationId();

        getOrder(organizationId, orderId);

        List<OrderEvent> events = orderEventRepository
                .findAllByOrganizationIdAndOrderIdOrderByOccurredAtAsc(organizationId, orderId);

        // Nomes dos responsáveis: somente usuários da mesma organização, e somente o nome.
        Set<UUID> userIds = events.stream()
                .map(event -> parseUuid(metadataValue(event, "user_id")))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<UUID, String> userNames = userIds.isEmpty()
                ? Map.of()
                : appUserRepository.findAllByOrganizationIdAndIdIn(organizationId, userIds)
                        .stream()
                        .collect(Collectors.toMap(AppUser::getId, AppUser::getName));

        return events.stream()
                .map(event -> toEventResponse(event, userNames))
                .toList();
    }

    // ------------------------------------------------------------------
    // Criação
    // ------------------------------------------------------------------

    /**
     * Cria o pedido e o snapshot do destinatário. O cliente é:
     * - o cliente já cadastrado com o mesmo documento (associado sem alteração); ou
     * - um cliente novo, cadastrado na mesma transação (bloco "customer"); ou
     * - o cliente informado por customerId/customerDocument (somente leitura).
     * O cadastro de um cliente existente nunca é alterado pelo pedido.
     */
    public OrderResponse create(AuthenticatedUser actor, OrderRequest request) {
        requireOrderManager(actor);

        // Cliente existente (customerId) e cliente novo (customer) são alternativos:
        // receber os dois é ambíguo, e nenhum deles é ignorado em silêncio.
        if (request != null && request.customer() != null && request.customerId() != null) {
            throw new IllegalArgumentException(
                    "Informe somente um: customerId (cliente já cadastrado) "
                            + "ou customer (dados para cadastrar um cliente novo).");
        }

        validate(request);

        UUID organizationId = actor.organizationId();

        // Cliente: analisado agora; um cadastro novo só é gravado depois que o pedido
        // passar em todas as regras, dentro da mesma transação.
        CustomerResolution customerResolution = request.customer() != null
                ? customerService.resolveForOrder(organizationId, request.customer())
                : null;

        Customer linkedCustomer = customerResolution == null
                ? resolveCustomer(organizationId, request)
                : customerResolution.existing();

        // Snapshot do destinatário: dados da requisição, completados com os dados do cliente
        // apenas onde não foram informados.
        RecipientSnapshot recipient = RecipientSnapshot.from(request);

        if (linkedCustomer != null) {
            recipient = recipient.withCustomerDefaults(linkedCustomer);
        } else {
            recipient = recipient.withCustomerDefaults(
                    customerResolution.name(),
                    customerResolution.document(),
                    customerResolution.phone(),
                    customerResolution.email());
        }

        Order order = new Order();
        order.setOrganizationId(organizationId);
        order.setSource(normalizeSource(request.source()));
        order.setExternalOrderId(blankToNull(request.externalOrderId()));

        ensureExternalIdIsUnique(organizationId, order);

        order.setOrderNumber(blankToNull(request.orderNumber()));
        order.setPlacedAt(request.placedAt());
        order.setShippingCost(money(request.shippingCost()));
        order.setDiscount(money(request.discount()));
        recipient.applyTo(order);
        order.setNotes(blankToNull(request.notes()));

        List<OrderItem> items = new ArrayList<>();
        int position = 1;

        for (OrderItemRequest itemRequest : request.items()) {
            OrderItem item = new OrderItem();
            item.setOrganizationId(organizationId);
            applyItem(item, itemRequest, position++);
            items.add(item);
        }

        applyTotals(order, items);

        boolean customerCreated = customerResolution != null && customerResolution.isNew();

        order.setCustomerId(customerResolution != null
                ? customerService.applyForOrder(organizationId, customerResolution).getId()
                : linkedCustomer.getId());

        Order saved = orderRepository.save(order);

        items.forEach(item -> item.setOrderId(saved.getId()));
        List<OrderItem> savedItems = orderItemRepository.saveAll(items);

        // Somente se o cliente foi cadastrado junto com o pedido; nenhum dado pessoal.
        Map<String, Object> customerHistory = new LinkedHashMap<>();
        customerHistory.put("created", customerCreated);

        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put("customer", customerHistory);

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("user_id", actor.userId().toString());
        metadata.put("status", saved.getStatus());
        metadata.put("changes", changes);

        registerEvent(saved, "order_created", "Pedido criado", null, metadata);

        // Pedido recém-criado ainda não tem entregas.
        return toResponse(saved, savedItems, false);
    }

    // ------------------------------------------------------------------
    // Edição
    // ------------------------------------------------------------------

    /**
     * Regras de edição (a mesma tabela do README e da tela de pedidos):
     * - com qualquer entrega não cancelada (available, accepted, in_route, delivered, failed):
     *   somente observações, em qualquer status;
     * - pedido importado: somente observações (dados de origem fiscal preservados);
     * - pending (manual): produtos, quantidades, cliente associado, valores, destinatário
     *   (nome, CPF/CNPJ, telefone, e-mail, endereço) e observações;
     * - picking / ready (manual): telefone, e-mail, endereço logístico e observações; produtos,
     *   quantidades, valores, cliente associado, nome e CPF/CNPJ do destinatário bloqueados;
     * - cancelled: nenhuma edição.
     * A edição altera apenas o snapshot do pedido; o cadastro do cliente nunca é alterado.
     * Itens já distribuídos em entregas (inclusive canceladas) são sempre preservados.
     */
    public OrderResponse update(
            AuthenticatedUser actor,
            UUID orderId,
            OrderRequest request) {

        requireOrderManager(actor);
        validate(request);

        if (request.customer() != null) {
            throw new IllegalArgumentException(
                    "O cadastro do cliente não é alterado pela edição do pedido. "
                            + "Use a área de clientes.");
        }

        UUID organizationId = actor.organizationId();

        // O pedido fica bloqueado (SELECT ... FOR UPDATE) até o fim da transação.
        Order order = getOrderForUpdate(organizationId, orderId);
        OrderStatus status = currentStatus(order);

        if (status == OrderStatus.CANCELLED) {
            throw new BusinessConflictException(
                    "Pedidos cancelados não podem ser editados.");
        }

        ensureOriginIsUnchanged(order, request);

        // Todas as entregas do pedido, lidas depois do bloqueio do pedido.
        OrderDeliverySummary deliveries = deliveryQueryService.summarize(organizationId, orderId);

        boolean manualOrder = DEFAULT_SOURCE.equals(order.getSource());

        Map<String, Object> changes = new LinkedHashMap<>();

        // Cliente associado: troca somente explícita (customerId), sem alterar cadastros.
        UUID customerId = resolveCustomer(organizationId, request).getId();

        if (!order.getCustomerId().equals(customerId)) {
            Map<String, Object> change = new LinkedHashMap<>();
            change.put("from", order.getCustomerId().toString());
            change.put("to", customerId.toString());
            changes.put("customer_id", change);
        }

        // Dados comerciais (não pessoais): registrados com valor anterior e novo.
        // placedAt ausente na requisição significa "manter a data atual".
        Instant placedAt = request.placedAt() != null ? request.placedAt() : order.getPlacedAt();

        trackChange(changes, "order_number", order.getOrderNumber(), blankToNull(request.orderNumber()));
        trackChange(changes, "placed_at", order.getPlacedAt(), placedAt);
        trackChange(changes, "shipping_cost", order.getShippingCost(), money(request.shippingCost()));
        trackChange(changes, "discount", order.getDiscount(), money(request.discount()));

        boolean commercialChanged = !changes.isEmpty();

        // Itens.
        List<OrderItem> currentItems = findItems(organizationId, orderId);
        ItemPlan itemPlan = planItems(currentItems, request.items());

        // Destinatário (snapshot do pedido): dados pessoais, registrados só pelos nomes dos campos.
        RecipientSnapshot currentRecipient = RecipientSnapshot.of(order);
        RecipientSnapshot recipient = RecipientSnapshot.forUpdate(request, currentRecipient);
        List<String> recipientFields = recipient.changedFieldsFrom(currentRecipient);

        // Somente observações nunca são bloqueadas (exceto em pedido cancelado).
        if (commercialChanged || itemPlan.hasChanges() || !recipientFields.isEmpty()) {
            ensureEditable(status, manualOrder, deliveries, commercialChanged, itemPlan, recipientFields);
        }

        if (!recipientFields.isEmpty()) {
            changes.put("recipient", Map.of("fields", List.copyOf(recipientFields)));
        }

        // Observações: editáveis em qualquer status, exceto cancelado.
        trackChange(changes, "notes", order.getNotes(), blankToNull(request.notes()));

        if (changes.isEmpty() && !itemPlan.hasChanges()) {
            return toResponse(order, currentItems, deliveries.hasActiveDeliveries());
        }

        // Aplicação das alterações autorizadas (somente no pedido).
        if (commercialChanged) {
            order.setCustomerId(customerId);
            order.setOrderNumber(blankToNull(request.orderNumber()));
            order.setPlacedAt(placedAt);
            order.setShippingCost(money(request.shippingCost()));
            order.setDiscount(money(request.discount()));
        }

        if (!recipientFields.isEmpty()) {
            recipient.applyTo(order);
        }

        order.setNotes(blankToNull(request.notes()));

        List<OrderItem> finalItems = currentItems;

        if (itemPlan.hasChanges()) {
            finalItems = applyItemPlan(organizationId, orderId, itemPlan);
            changes.put("items", itemPlan.summary());
        }

        if (commercialChanged || itemPlan.hasChanges()) {
            applyTotals(order, finalItems);
        }

        Order saved = orderRepository.save(order);

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("user_id", actor.userId().toString());
        metadata.put("status", status.code());
        metadata.put("changes", changes);

        String title = status == OrderStatus.PENDING
                ? "Pedido atualizado"
                : "Correção de dados durante " + status.label();

        registerEvent(saved, "order_updated", title, null, metadata);

        return toResponse(saved, finalItems, deliveries.hasActiveDeliveries());
    }

    static final String ACTIVE_DELIVERIES_MESSAGE =
            "Este pedido possui entregas vinculadas que não foram canceladas. "
                    + "Apenas as observações podem ser editadas.";

    /**
     * Bloqueios de edição de tudo o que não é observação, nesta ordem: entregas não
     * canceladas, pedido importado, status (picking/ready) e quantidades já distribuídas.
     */
    private static void ensureEditable(
            OrderStatus status,
            boolean manualOrder,
            OrderDeliverySummary deliveries,
            boolean commercialChanged,
            ItemPlan itemPlan,
            List<String> recipientFields) {

        // Entrega não cancelada em qualquer status: a entrega guarda a própria cópia dos dados.
        if (deliveries.hasActiveDeliveries()) {
            throw new BusinessConflictException(ACTIVE_DELIVERIES_MESSAGE);
        }

        if (!manualOrder) {
            if (commercialChanged) {
                throw new BusinessConflictException(commercialLockMessage(status, false));
            }

            if (itemPlan.hasChanges()) {
                throw new BusinessConflictException(itemLockMessage(status, false));
            }

            throw new BusinessConflictException(
                    "Pedido importado: os dados do destinatário são preservados como recebidos "
                            + "e não podem ser alterados. Apenas as observações podem ser editadas.");
        }

        if (status != OrderStatus.PENDING) {
            if (commercialChanged) {
                throw new BusinessConflictException(commercialLockMessage(status, true));
            }

            if (itemPlan.hasChanges()) {
                throw new BusinessConflictException(itemLockMessage(status, true));
            }

            if (recipientFields.contains(RecipientSnapshot.NAME)
                    || recipientFields.contains(RecipientSnapshot.DOCUMENT)) {
                throw new BusinessConflictException(
                        "Com o pedido em " + status.label() + ", o nome e o CPF/CNPJ do destinatário "
                                + "não podem ser alterados. Corrija apenas telefone, e-mail, "
                                + "endereço e observações.");
            }
        }

        if (itemPlan.hasChanges()) {
            ensureAllocatedItemsArePreserved(itemPlan, deliveries);
        }
    }

    // ------------------------------------------------------------------
    // Alteração de status
    // ------------------------------------------------------------------

    public OrderResponse updateStatus(
            AuthenticatedUser actor,
            UUID orderId,
            OrderStatusUpdateRequest request) {

        requireOrderManager(actor);

        if (request == null) {
            throw new IllegalArgumentException("Status do pedido não informado.");
        }

        OrderStatus target = OrderStatus.fromCode(request.status());
        String reason = blankToNull(request.reason());

        if (target == OrderStatus.CANCELLED && reason == null) {
            throw new IllegalArgumentException("Informe o motivo do cancelamento.");
        }

        UUID organizationId = actor.organizationId();

        Order order = getOrderForUpdate(organizationId, orderId);
        OrderStatus current = currentStatus(order);

        if (current == target) {
            throw new BusinessConflictException(
                    "O pedido já está com o status " + target.label() + ".");
        }

        if (!current.canTransitionTo(target)) {
            throw new BusinessConflictException(
                    "Não é possível alterar o pedido de "
                            + current.label() + " para " + target.label() + ".");
        }

        OrderDeliverySummary deliveries = deliveryQueryService.summarize(organizationId, orderId);

        if (target == OrderStatus.CANCELLED) {
            if (deliveries.hasInRouteOrFinishedDeliveries()) {
                throw new BusinessConflictException(
                        "O pedido possui entregas em rota ou concluídas e não pode ser cancelado.");
            }

            if (deliveries.hasActiveDeliveries()) {
                throw new BusinessConflictException(
                        "O pedido possui entregas vinculadas que ainda não foram canceladas. "
                                + "Cancele as entregas antes de cancelar o pedido.");
            }
        }

        if (current.isStepBackTo(target) && deliveries.hasActiveDeliveries()) {
            throw new BusinessConflictException(
                    "O pedido possui entregas vinculadas e não pode voltar para "
                            + target.label() + ".");
        }

        order.setStatus(target.code());
        Order saved = orderRepository.save(order);

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("user_id", actor.userId().toString());
        metadata.put("from", current.code());
        metadata.put("to", target.code());

        if (reason != null) {
            metadata.put("reason", reason);
        }

        registerEvent(
                saved,
                "order_status_changed",
                "Status alterado para " + target.label(),
                reason,
                metadata);

        return toResponse(saved, findItems(organizationId, orderId), deliveries.hasActiveDeliveries());
    }

    // ------------------------------------------------------------------
    // Regras auxiliares
    // ------------------------------------------------------------------

    private void requireOrderManager(AuthenticatedUser actor) {
        if (actor == null || !actor.canManageOrders()) {
            throw new AccessDeniedException(MANAGER_ONLY_MESSAGE);
        }
    }

    private Order getOrder(UUID organizationId, UUID orderId) {
        return orderRepository
                .findByOrganizationIdAndId(organizationId, orderId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Pedido não encontrado."));
    }

    private Order getOrderForUpdate(UUID organizationId, UUID orderId) {
        return orderRepository
                .findForUpdate(organizationId, orderId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Pedido não encontrado."));
    }

    private List<OrderItem> findItems(UUID organizationId, UUID orderId) {
        return orderItemRepository
                .findAllByOrganizationIdAndOrderIdOrderByPositionAsc(
                        organizationId,
                        orderId);
    }

    private static OrderStatus currentStatus(Order order) {
        try {
            return OrderStatus.fromCode(order.getStatus());
        } catch (IllegalArgumentException exception) {
            throw new BusinessConflictException(
                    "O pedido está com um status não reconhecido (" + order.getStatus()
                            + "). Alterações bloqueadas até a correção do status.");
        }
    }

    /** Origem do pedido (documento de origem) não muda depois da criação. */
    private static void ensureOriginIsUnchanged(Order order, OrderRequest request) {
        if (request.source() != null && !request.source().isBlank()
                && !normalizeSource(request.source()).equals(order.getSource())) {
            throw new BusinessConflictException(
                    "A origem do pedido não pode ser alterada.");
        }

        String externalOrderId = blankToNull(request.externalOrderId());

        if (externalOrderId != null && !externalOrderId.equals(order.getExternalOrderId())) {
            throw new BusinessConflictException(
                    "O identificador externo do pedido não pode ser alterado.");
        }
    }

    private static String commercialLockMessage(OrderStatus status, boolean manualOrder) {
        if (!manualOrder) {
            return "Pedidos importados preservam cliente e valores do documento de origem.";
        }

        return "Com o pedido em " + status.label()
                + ", cliente, número e valores não podem ser alterados.";
    }

    private static String itemLockMessage(OrderStatus status, boolean manualOrder) {
        if (!manualOrder) {
            return "Pedidos importados preservam os produtos do documento de origem.";
        }

        return "Com o pedido em " + status.label()
                + ", produtos e quantidades não podem ser alterados.";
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

        // Limites das colunas de orders (V2), com mensagem específica.
        InputLimits.requireMaxLength(blankToNull(request.orderNumber()), 100, "Número do pedido");
        InputLimits.requireMaxLength(blankToNull(request.externalOrderId()), 150, "Identificador externo do pedido");
        InputLimits.requireMaxLength(blankToNull(request.source()), 50, "Origem do pedido");
        requireAmountWithinLimit(request.shippingCost(), "O frete");
        requireAmountWithinLimit(request.discount(), "O desconto");

        Set<UUID> itemIds = new HashSet<>();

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

            // Limites das colunas de order_items (V3).
            InputLimits.requireMaxLength(blankToNull(item.sku()), 100, "SKU");
            InputLimits.requireMaxLength(item.productName().trim(), 200, "Nome do produto");
            InputLimits.requireMaxLength(blankToNull(item.unit()), 20, "Unidade");
            requireAmountWithinLimit(item.unitPrice(), "O preço unitário");
            requireAmountWithinLimit(item.discount(), "O desconto do item");

            if (item.quantity().compareTo(MAX_QUANTITY) >= 0) {
                throw new IllegalArgumentException("A quantidade do item é maior que o limite permitido.");
            }

            if (item.id() != null && !itemIds.add(item.id())) {
                throw new IllegalArgumentException("Item repetido no pedido.");
            }
        }
    }

    /** Cliente indicado por customerId ou customerDocument, somente leitura. */
    private Customer resolveCustomer(UUID organizationId, OrderRequest request) {
        if (request.customerId() != null) {
            return customerRepository
                    .findByOrganizationIdAndId(organizationId, request.customerId())
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Cliente não encontrado."));
        }

        // CPF ou CNPJ (inclusive alfanumérico); letras não são removidas.
        String document = TaxDocuments.normalize(request.customerDocument());

        if (document == null) {
            throw new IllegalArgumentException(
                    "Informe o cliente ou o documento do cliente.");
        }

        return customerRepository
                .findByOrganizationIdAndDocument(organizationId, document)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Cliente não encontrado para o documento informado."));
    }

    private void ensureExternalIdIsUnique(UUID organizationId, Order order) {
        if (order.getExternalOrderId() == null) {
            return;
        }

        orderRepository
                .findByOrganizationIdAndSourceAndExternalOrderId(
                        organizationId,
                        order.getSource(),
                        order.getExternalOrderId())
                .ifPresent(existing -> {
                    // 409, igual à violação do índice único detectada pelo banco em gravações simultâneas.
                    throw new BusinessConflictException(
                            DataIntegrityErrors.DUPLICATE_ORDER_EXTERNAL_ID_MESSAGE);
                });
    }

    // ------------------------------------------------------------------
    // Itens: atualização pelo id, sem apagar e recriar
    // ------------------------------------------------------------------

    private record ItemUpdate(OrderItem item, OrderItemRequest request, int position) {
    }

    private record ItemPlan(
            List<ItemUpdate> changed,
            List<ItemUpdate> unchanged,
            List<ItemUpdate> added,
            List<OrderItem> removed) {

        boolean hasChanges() {
            return !changed.isEmpty() || !added.isEmpty() || !removed.isEmpty();
        }

        Map<String, Object> summary() {
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("added", added.size());
            summary.put("updated", changed.size());
            summary.put("removed", removed.size());
            return summary;
        }
    }

    private static ItemPlan planItems(List<OrderItem> currentItems, List<OrderItemRequest> requests) {
        Map<UUID, OrderItem> currentById = currentItems.stream()
                .collect(Collectors.toMap(OrderItem::getId, Function.identity()));

        List<ItemUpdate> changed = new ArrayList<>();
        List<ItemUpdate> unchanged = new ArrayList<>();
        List<ItemUpdate> added = new ArrayList<>();
        Set<UUID> kept = new HashSet<>();

        int position = 1;

        for (OrderItemRequest request : requests) {
            if (request.id() == null) {
                added.add(new ItemUpdate(null, request, position++));
                continue;
            }

            OrderItem current = currentById.get(request.id());

            if (current == null) {
                throw new IllegalArgumentException("Item não pertence a este pedido.");
            }

            kept.add(current.getId());

            ItemUpdate update = new ItemUpdate(current, request, position++);

            if (isSameItem(current, request)) {
                unchanged.add(update);
            } else {
                changed.add(update);
            }
        }

        List<OrderItem> removed = currentItems.stream()
                .filter(item -> !kept.contains(item.getId()))
                .toList();

        return new ItemPlan(changed, unchanged, added, removed);
    }

    /** Compara o conteúdo do item; a posição na lista não conta como alteração de produto. */
    private static boolean isSameItem(OrderItem current, OrderItemRequest request) {
        return Objects.equals(current.getSku(), blankToNull(request.sku()))
                && Objects.equals(current.getProductName(), request.productName().trim())
                && Objects.equals(current.getDescription(), blankToNull(request.description()))
                && Objects.equals(current.getUnit(), blankToNull(request.unit()))
                && sameAmount(current.getQuantity(), request.quantity())
                && sameAmount(current.getUnitPrice(), money(request.unitPrice()))
                && sameAmount(current.getDiscount(), money(request.discount()));
    }

    /** Quantidades já distribuídas em entregas nunca são liberadas por uma edição do pedido. */
    private static void ensureAllocatedItemsArePreserved(ItemPlan plan, OrderDeliverySummary deliveries) {
        for (OrderItem removed : plan.removed()) {
            if (deliveries.isAllocated(removed.getId())) {
                throw new BusinessConflictException(
                        "O produto \"" + removed.getProductName()
                                + "\" já foi distribuído em entregas e não pode ser removido.");
            }
        }

        for (ItemUpdate update : plan.changed()) {
            OrderItem item = update.item();
            BigDecimal allocated = deliveries.allocatedQuantity(item.getId());

            if (allocated.signum() <= 0) {
                continue;
            }

            boolean productChanged =
                    !Objects.equals(item.getSku(), blankToNull(update.request().sku()))
                            || !Objects.equals(item.getProductName(), update.request().productName().trim());

            if (productChanged) {
                throw new BusinessConflictException(
                        "O produto \"" + item.getProductName()
                                + "\" já foi distribuído em entregas e não pode ser trocado.");
            }

            if (update.request().quantity().compareTo(allocated) < 0) {
                throw new BusinessConflictException(
                        "A quantidade de \"" + item.getProductName()
                                + "\" não pode ficar abaixo do já distribuído em entregas ("
                                + allocated.stripTrailingZeros().toPlainString() + ").");
            }
        }
    }

    private List<OrderItem> applyItemPlan(UUID organizationId, UUID orderId, ItemPlan plan) {
        List<OrderItem> toSave = new ArrayList<>();

        for (ItemUpdate update : plan.changed()) {
            applyItem(update.item(), update.request(), update.position());
            toSave.add(update.item());
        }

        for (ItemUpdate update : plan.unchanged()) {
            update.item().setPosition(update.position());
            toSave.add(update.item());
        }

        for (ItemUpdate update : plan.added()) {
            OrderItem item = new OrderItem();
            item.setOrganizationId(organizationId);
            item.setOrderId(orderId);
            applyItem(item, update.request(), update.position());
            toSave.add(item);
        }

        if (!plan.removed().isEmpty()) {
            orderItemRepository.deleteAll(plan.removed());
        }

        List<OrderItem> saved = new ArrayList<>(orderItemRepository.saveAll(toSave));
        saved.sort((left, right) -> Integer.compare(left.getPosition(), right.getPosition()));

        return saved;
    }

    private static void applyItem(OrderItem item, OrderItemRequest request, int position) {
        item.setSku(blankToNull(request.sku()));
        item.setProductName(request.productName().trim());
        item.setDescription(blankToNull(request.description()));
        item.setQuantity(request.quantity());
        item.setUnit(blankToNull(request.unit()));
        item.setUnitPrice(money(request.unitPrice()));
        item.setDiscount(money(request.discount()));
        item.setPosition(position);

        BigDecimal gross = item.getUnitPrice()
                .multiply(item.getQuantity())
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal itemTotal = gross.subtract(item.getDiscount());

        if (itemTotal.signum() < 0) {
            throw new IllegalArgumentException(
                    "O desconto do item não pode ser maior que o seu valor.");
        }

        item.setTotal(itemTotal);
    }

    private static void applyTotals(Order order, List<OrderItem> items) {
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

    // ------------------------------------------------------------------
    // Histórico
    // ------------------------------------------------------------------

    private void registerEvent(
            Order order,
            String type,
            String title,
            String description,
            Map<String, Object> metadata) {

        OrderEvent event = new OrderEvent();
        event.setOrganizationId(order.getOrganizationId());
        event.setOrderId(order.getId());
        event.setEventType(type);
        event.setTitle(title);
        event.setDescription(description);
        event.setSource(DEFAULT_SOURCE);
        event.setMetadata(new HashMap<>(metadata));

        orderEventRepository.save(event);
    }

    private OrderEventResponse toEventResponse(OrderEvent event, Map<UUID, String> userNames) {
        UUID userId = parseUuid(metadataValue(event, "user_id"));

        OrderEventResponse.PerformedBy performedBy = userId == null
                ? null
                : new OrderEventResponse.PerformedBy(userId, userNames.get(userId));

        return new OrderEventResponse(
                event.getId(),
                event.getEventType(),
                event.getTitle(),
                event.getDescription(),
                event.getOccurredAt(),
                performedBy,
                metadataValue(event, "from"),
                metadataValue(event, "to"),
                publicChanges(event));
    }

    /**
     * Campos com dados pessoais do destinatário. Eventos novos já não guardam esses valores
     * (só changes.recipient.fields), mas eventos antigos, gravados por versões anteriores,
     * podem conter valor anterior e novo. Na apresentação, eles viram apenas {changed: true}.
     * Nomes em snake_case (formato do histórico) e camelCase (por segurança).
     */
    private static final Set<String> PERSONAL_CHANGE_FIELDS = Set.of(
            "recipient_name", "recipientName",
            "recipient_document", "recipientDocument",
            "recipient_phone", "recipientPhone",
            "recipient_email", "recipientEmail",
            "postal_code", "postalCode",
            "street",
            "address_number", "addressNumber",
            "complement",
            "neighborhood",
            "city",
            "state",
            "country_code", "countryCode",
            "address",
            "name", "document", "phone", "email");

    private static final Map<String, Object> CHANGED_WITHOUT_VALUES = Map.of("changed", true);

    /**
     * Allowlist de campos operacionais (não pessoais) cujo valor anterior e novo pode ser
     * exibido no histórico: número do pedido, data, frete e desconto.
     */
    private static final Set<String> OPERATIONAL_VALUE_FIELDS = Set.of(
            "order_number",
            "placed_at",
            "shipping_cost",
            "discount");

    /**
     * Campos de texto livre: são gravados com valor anterior e novo, mas podem conter
     * telefone, endereço ou documento digitados pelo usuário. Na exibição viram apenas
     * {changed: true}.
     */
    private static final Set<String> FREE_TEXT_CHANGE_FIELDS = Set.of("notes");

    /** Contadores do resumo de itens ({@code ItemPlan.summary()}). */
    private static final List<String> ITEM_SUMMARY_COUNTERS = List.of("added", "updated", "removed");

    /**
     * Alterações para exibição, montadas por allowlist:
     * <ul>
     *   <li>campos operacionais autorizados: somente {@code from}/{@code to} escalares;</li>
     *   <li>texto livre ({@code notes}): apenas {@code {changed: true}};</li>
     *   <li>{@code items}: somente os contadores numéricos added/updated/removed;</li>
     *   <li>dados pessoais conhecidos e {@code customer_id}: apenas {@code {changed: true}};</li>
     *   <li>blocos {@code recipient}/{@code customer}: somente nomes de campos e indicador de criação;</li>
     *   <li>qualquer outra chave é descartada, sem copiar valores.</li>
     * </ul>
     */
    private static Map<String, Object> publicChanges(OrderEvent event) {
        Map<String, Object> metadata = event.getMetadata();
        Object raw = metadata == null ? null : metadata.get("changes");

        Map<String, Object> changes = new LinkedHashMap<>();

        // Eventos de criação gravados antes da correção guardavam metadata.customer fora de
        // "changes". Só o indicador "created" é aproveitado (fieldNamesOnly).
        if (metadata != null
                && metadata.get("customer") instanceof Map<?, ?> legacyCustomer
                && !(raw instanceof Map<?, ?> current && current.containsKey("customer"))) {
            changes.put("customer", fieldNamesOnly(legacyCustomer));
        }

        if (!(raw instanceof Map<?, ?> rawChanges)) {
            return changes.isEmpty() ? Map.of() : changes;
        }

        rawChanges.forEach((key, value) -> {
            if (!(key instanceof String field)) {
                return;
            }

            if (PERSONAL_CHANGE_FIELDS.contains(field)
                    || FREE_TEXT_CHANGE_FIELDS.contains(field)
                    || "customer_id".equals(field)) {
                changes.put(field, CHANGED_WITHOUT_VALUES);
            } else if ("recipient".equals(field) || "customer".equals(field)) {
                changes.put(field, fieldNamesOnly(value));
            } else if (OPERATIONAL_VALUE_FIELDS.contains(field)) {
                changes.put(field, operationalValueChange(value));
            } else if ("items".equals(field)) {
                changes.put(field, itemSummaryOnly(value));
            }
            // Campos desconhecidos: descartados por completo.
        });

        return changes;
    }

    /**
     * Valor anterior e novo de um campo operacional autorizado. Exige as duas chaves
     * {@code from} e {@code to}, ambas escalares (texto, número, booleano ou nulo); caso
     * contrário devolve só {changed: true}, sem valor parcial. Estruturas aninhadas ou
     * outras chaves nunca são devolvidas.
     */
    private static Map<String, Object> operationalValueChange(Object value) {
        if (!(value instanceof Map<?, ?> change)
                || !change.containsKey("from")
                || !change.containsKey("to")
                || !isScalar(change.get("from"))
                || !isScalar(change.get("to"))) {
            return CHANGED_WITHOUT_VALUES;
        }

        Map<String, Object> safe = new LinkedHashMap<>();
        safe.put("from", change.get("from"));
        safe.put("to", change.get("to"));
        return safe;
    }

    /** Resumo de itens: somente os contadores numéricos conhecidos. */
    private static Map<String, Object> itemSummaryOnly(Object value) {
        if (!(value instanceof Map<?, ?> summary)) {
            return CHANGED_WITHOUT_VALUES;
        }

        Map<String, Object> safe = new LinkedHashMap<>();

        for (String counter : ITEM_SUMMARY_COUNTERS) {
            if (summary.get(counter) instanceof Number count) {
                safe.put(counter, count);
            }
        }

        return safe.isEmpty() ? CHANGED_WITHOUT_VALUES : safe;
    }

    private static boolean isScalar(Object value) {
        return value == null
                || value instanceof String
                || value instanceof Number
                || value instanceof Boolean;
    }

    /**
     * Blocos "recipient" (atual) e "customer" (versões anteriores): somente a lista de nomes
     * de campos e o indicador de cadastro novo, descartando qualquer outro conteúdo.
     */
    private static Map<String, Object> fieldNamesOnly(Object value) {
        Map<String, Object> safe = new LinkedHashMap<>();

        if (!(value instanceof Map<?, ?> block)) {
            safe.put("changed", true);
            return safe;
        }

        if (block.get("fields") instanceof List<?> fields) {
            safe.put("fields", fields.stream()
                    .filter(String.class::isInstance)
                    .map(String.class::cast)
                    .filter(PERSONAL_CHANGE_FIELDS::contains)
                    .toList());
        }

        if (block.get("created") instanceof Boolean created) {
            safe.put("created", created);
        }

        if (safe.isEmpty()) {
            safe.put("changed", true);
        }

        return safe;
    }

    private static String metadataValue(OrderEvent event, String key) {
        Object value = event.getMetadata() == null ? null : event.getMetadata().get(key);
        return value == null ? null : value.toString();
    }

    private static UUID parseUuid(String value) {
        if (value == null) {
            return null;
        }

        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static void trackChange(
            Map<String, Object> changes,
            String field,
            Object before,
            Object after) {

        boolean same = before instanceof BigDecimal left && after instanceof BigDecimal right
                ? left.compareTo(right) == 0
                : Objects.equals(before, after);

        if (same) {
            return;
        }

        Map<String, Object> change = new LinkedHashMap<>();
        change.put("from", toHistoryValue(before));
        change.put("to", toHistoryValue(after));
        changes.put(field, change);
    }

    private static Object toHistoryValue(Object value) {
        if (value == null) {
            return null;
        }

        if (value instanceof BigDecimal decimal) {
            return decimal.toPlainString();
        }

        if (value instanceof UUID || value instanceof Instant) {
            return value.toString();
        }

        return value;
    }

    // ------------------------------------------------------------------
    // Conversões
    // ------------------------------------------------------------------

    private OrderResponse toResponse(Order order, List<OrderItem> items, boolean hasActiveDeliveries) {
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
                order.getRecipientDocument(),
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
                order.getUpdatedAt(),
                hasActiveDeliveries);
    }

    private static boolean sameAmount(BigDecimal left, BigDecimal right) {
        if (left == null || right == null) {
            return left == right;
        }

        return left.compareTo(right) == 0;
    }

    /** NUMERIC(12,2): até 9.999.999.999,99. */
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("10000000000");

    /** NUMERIC(12,3): até 999.999.999,999. */
    private static final BigDecimal MAX_QUANTITY = new BigDecimal("1000000000");

    private static void requireAmountWithinLimit(BigDecimal value, String label) {
        if (value != null && value.compareTo(MAX_AMOUNT) >= 0) {
            throw new IllegalArgumentException(label + " é maior que o limite permitido.");
        }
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
                : source.trim().toLowerCase(Locale.ROOT);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
