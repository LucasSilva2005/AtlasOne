package com.atlasone.api.order.controller;

import com.atlasone.api.common.exception.GlobalExceptionHandler;
import com.atlasone.api.customer.dto.CustomerData;
import com.atlasone.api.customer.entity.Customer;
import com.atlasone.api.customer.repository.CustomerRepository;
import com.atlasone.api.customer.service.CustomerResolution;
import com.atlasone.api.customer.service.CustomerService;
import com.atlasone.api.delivery.service.DeliveryQueryService;
import com.atlasone.api.delivery.service.OrderDeliverySummary;
import com.atlasone.api.order.entity.Order;
import com.atlasone.api.order.entity.OrderEvent;
import com.atlasone.api.order.entity.OrderItem;
import com.atlasone.api.order.repository.OrderEventRepository;
import com.atlasone.api.order.repository.OrderItemRepository;
import com.atlasone.api.order.repository.OrderRepository;
import com.atlasone.api.order.service.OrderService;
import com.atlasone.api.user.repository.AppUserRepository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Requisições HTTP reais ao controller (sem banco): controller, OrderService, tratamento de
 * erros e serialização. O usuário autenticado é colocado no SecurityContext como o filtro
 * JWT faria.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OrderControllerHttpTest {

    private static final UUID ORG = UUID.randomUUID();
    private static final UUID USER = UUID.randomUUID();
    private static final UUID ORDER_ID = UUID.randomUUID();
    private static final UUID CUSTOMER_ID = UUID.randomUUID();
    private static final UUID ITEM_ID = UUID.randomUUID();

    @Mock private OrderRepository orderRepository;
    @Mock private OrderItemRepository orderItemRepository;
    @Mock private OrderEventRepository orderEventRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private DeliveryQueryService deliveryQueryService;
    @Mock private CustomerService customerService;
    @Mock private AppUserRepository appUserRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        OrderService orderService = new OrderService(
                orderRepository, orderItemRepository, orderEventRepository,
                customerRepository, deliveryQueryService, customerService, appUserRepository);

        mockMvc = MockMvcBuilders.standaloneSetup(new OrderController(orderService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();

        Order order = new Order();
        ReflectionTestUtils.setField(order, "id", ORDER_ID);
        order.setOrganizationId(ORG);
        order.setCustomerId(UUID.randomUUID());
        order.setRecipientDocument("12ABC34501DE35");

        when(orderRepository.findAllByOrganizationIdOrderByCreatedAtDesc(ORG)).thenReturn(List.of(order));
        when(orderRepository.findByOrganizationIdAndId(ORG, ORDER_ID)).thenReturn(Optional.of(order));
        when(orderItemRepository.findAllByOrganizationIdAndOrderIdInOrderByPositionAsc(any(), any()))
                .thenReturn(List.of());
        when(orderItemRepository.findAllByOrganizationIdAndOrderIdOrderByPositionAsc(any(), any()))
                .thenReturn(List.of());
        when(orderEventRepository.findAllByOrganizationIdAndOrderIdOrderByOccurredAtAsc(ORG, ORDER_ID))
                .thenReturn(List.of());

        Customer customer = Customer.newForOrganization(ORG);
        ReflectionTestUtils.setField(customer, "id", CUSTOMER_ID);
        customer.setName("Maria");

        when(customerRepository.findByOrganizationIdAndId(ORG, CUSTOMER_ID)).thenReturn(Optional.of(customer));
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(orderItemRepository.saveAll(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(customerService.applyForOrder(eq(ORG), any())).thenReturn(customer);
        when(deliveryQueryService.summarize(eq(ORG), any())).thenReturn(OrderDeliverySummary.empty());
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void motoristaRecebe403AoListarPedidos() throws Exception {
        authenticateAs("driver");

        mockMvc.perform(get("/api/v1/orders"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Somente administradores e operadores podem acessar pedidos."));

        verifyNoInteractions(orderRepository);
    }

    @Test
    void motoristaRecebe403AoConsultarPedido() throws Exception {
        authenticateAs("driver");

        mockMvc.perform(get("/api/v1/orders/{id}", ORDER_ID))
                .andExpect(status().isForbidden());

        verifyNoInteractions(orderRepository);
    }

    @Test
    void motoristaRecebe403AoConsultarHistorico() throws Exception {
        authenticateAs("driver");

        mockMvc.perform(get("/api/v1/orders/{id}/events", ORDER_ID))
                .andExpect(status().isForbidden());

        verifyNoInteractions(orderRepository, orderEventRepository);
    }

    @Test
    void administradorListaPedidos() throws Exception {
        authenticateAs("admin");

        mockMvc.perform(get("/api/v1/orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(ORDER_ID.toString()));
    }

    @Test
    void operadorConsultaPedidoEHistorico() throws Exception {
        authenticateAs("operator");

        mockMvc.perform(get("/api/v1/orders/{id}", ORDER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ORDER_ID.toString()))
                .andExpect(jsonPath("$.recipientDocument").value("12ABC34501DE35"));

        mockMvc.perform(get("/api/v1/orders/{id}/events", ORDER_ID))
                .andExpect(status().isOk());
    }

    @Test
    void pedidoDeOutraOrganizacaoRetorna404() throws Exception {
        authenticateAs("admin");

        mockMvc.perform(get("/api/v1/orders/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------
    // Criação: customer e customerId são alternativos
    // ------------------------------------------------------------------

    @Test
    void criacaoComCustomerECustomerIdJuntosRetorna400() throws Exception {
        authenticateAs("operator");

        String body = orderJson(
                "\"customerId\": \"" + CUSTOMER_ID + "\", "
                        + "\"customer\": {\"name\": \"Maria\", \"document\": \"123.456.789-09\"}");

        mockMvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(
                        "Informe somente um: customerId (cliente já cadastrado) "
                                + "ou customer (dados para cadastrar um cliente novo)."));

        verifyNoInteractions(customerService, orderRepository, orderEventRepository);
    }

    @Test
    void criacaoSomenteComCustomerIdRetorna201() throws Exception {
        authenticateAs("operator");

        mockMvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson("\"customerId\": \"" + CUSTOMER_ID + "\"")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerId").value(CUSTOMER_ID.toString()));

        verifyNoInteractions(customerService);
    }

    @Test
    void criacaoSomenteComCustomerRetorna201() throws Exception {
        authenticateAs("admin");
        when(customerService.resolveForOrder(eq(ORG), any(CustomerData.class)))
                .thenReturn(new CustomerResolution(null, "Pedro", null, null, null));

        mockMvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson("\"customer\": {\"name\": \"Pedro\"}")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerId").value(CUSTOMER_ID.toString()));

        verify(customerService).applyForOrder(eq(ORG), any());
    }

    // ------------------------------------------------------------------
    // Token: sem "sub" = 401; sem organização = 403
    // ------------------------------------------------------------------

    @Test
    void tokenSemSubRetorna401() throws Exception {
        authenticateWith(null, ORG.toString(), "admin");

        mockMvc.perform(get("/api/v1/orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Usuário não encontrado no token."));

        verifyNoInteractions(orderRepository);
    }

    @Test
    void tokenComSubInvalidoRetorna401() throws Exception {
        authenticateWith("nao-e-uuid", ORG.toString(), "admin");

        mockMvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson("\"customerId\": \"" + CUSTOMER_ID + "\"")))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(orderRepository, orderEventRepository);
    }

    @Test
    void tokenSemOrganizacaoRetorna403() throws Exception {
        authenticateWith(USER.toString(), null, "admin");

        mockMvc.perform(get("/api/v1/orders/{id}", ORDER_ID))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Organização não encontrada no token."));

        verifyNoInteractions(orderRepository);
    }

    @Test
    void tokenComOrganizacaoInvalidaRetorna403() throws Exception {
        authenticateWith(USER.toString(), "org-invalida", "operator");

        mockMvc.perform(get("/api/v1/orders"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(orderRepository);
    }

    // ------------------------------------------------------------------
    // Identificador externo duplicado e dados inválidos
    // ------------------------------------------------------------------

    @Test
    void identificadorExternoDuplicadoRetorna409() throws Exception {
        authenticateAs("admin");
        when(orderRepository.findByOrganizationIdAndSourceAndExternalOrderId(ORG, "bling", "BL-1"))
                .thenReturn(Optional.of(new Order()));

        mockMvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson("\"customerId\": \"" + CUSTOMER_ID + "\", "
                                + "\"source\": \"bling\", \"externalOrderId\": \"BL-1\"")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Já existe um pedido com este identificador externo."));

        verify(orderRepository, never()).save(any());
    }

    @Test
    void identificadorExternoDuplicadoNaCorridaComOBancoRetorna409() throws Exception {
        authenticateAs("admin");
        when(orderRepository.save(any(Order.class))).thenThrow(new DataIntegrityViolationException("duplicate key",
                new ConstraintViolationException("duplicate key", new SQLException(), "uq_orders_external_id")));

        mockMvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson("\"customerId\": \"" + CUSTOMER_ID + "\", "
                                + "\"source\": \"bling\", \"externalOrderId\": \"BL-2\"")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Já existe um pedido com este identificador externo."));
    }

    @Test
    void paisComTresLetrasRetorna400() throws Exception {
        authenticateAs("operator");

        mockMvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson("\"customerId\": \"" + CUSTOMER_ID + "\", \"countryCode\": \"BRA\"")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("País deve ser informado com 2 letras (ex.: BR)."));

        verify(orderRepository, never()).save(any());
    }

    @Test
    void estadoAcimaDoLimiteRetorna400() throws Exception {
        authenticateAs("operator");

        mockMvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson("\"customerId\": \"" + CUSTOMER_ID + "\", \"state\": \""
                                + "S".repeat(101) + "\"")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Estado deve ter no máximo 100 caracteres."));
    }

    @Test
    void produtoSemNomeRetorna400() throws Exception {
        authenticateAs("operator");

        mockMvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\": \"" + CUSTOMER_ID + "\", \"recipientName\": \"Maria\", "
                                + "\"items\": [{\"productName\": \" \", \"quantity\": 1, \"unitPrice\": 0}]}"))
                .andExpect(status().isBadRequest());

        verify(orderRepository, never()).save(any());
    }

    // ------------------------------------------------------------------
    // Edição: entregas não canceladas e regras por status
    // ------------------------------------------------------------------

    @Test
    void consultaInformaEntregasAtivas() throws Exception {
        authenticateAs("operator");
        when(deliveryQueryService.findOrdersWithActiveDeliveries(ORG, List.of(ORDER_ID)))
                .thenReturn(Set.of(ORDER_ID));

        mockMvc.perform(get("/api/v1/orders/{id}", ORDER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasActiveDeliveries").value(true));
    }

    @Test
    void comEntregaAtivaSomenteObservacoesPodemSerEditadas() throws Exception {
        authenticateAs("admin");
        Order order = editableOrder("pending");
        when(deliveryQueryService.summarize(ORG, ORDER_ID))
                .thenReturn(new OrderDeliverySummary(List.of("cancelled", "accepted"), Map.of()));

        mockMvc.perform(put("/api/v1/orders/{id}", ORDER_ID).contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("(11) 98888-8888", "Maria", null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(
                        "Este pedido possui entregas vinculadas que não foram canceladas. "
                                + "Apenas as observações podem ser editadas."));

        mockMvc.perform(put("/api/v1/orders/{id}", ORDER_ID).contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("(11) 91111-1111", "Maria", "Portão azul")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notes").value("Portão azul"))
                .andExpect(jsonPath("$.hasActiveDeliveries").value(true));

        org.assertj.core.api.Assertions.assertThat(order.getRecipientPhone()).isEqualTo("(11) 91111-1111");
    }

    @Test
    void emSeparacaoNomeBloqueadoETelefonePermitido() throws Exception {
        authenticateAs("operator");
        Order order = editableOrder("picking");

        mockMvc.perform(put("/api/v1/orders/{id}", ORDER_ID).contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("(11) 91111-1111", "Outro Nome", null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString(
                        "o nome e o CPF/CNPJ do destinatário não podem ser alterados")));

        mockMvc.perform(put("/api/v1/orders/{id}", ORDER_ID).contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("(11) 92222-2222", "Maria", null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recipientPhone").value("(11) 92222-2222"))
                .andExpect(jsonPath("$.hasActiveDeliveries").value(false));

        org.assertj.core.api.Assertions.assertThat(order.getRecipientName()).isEqualTo("Maria");
    }

    @Test
    void recebidoPermiteAlterarNome() throws Exception {
        authenticateAs("operator");
        editableOrder("pending");

        mockMvc.perform(put("/api/v1/orders/{id}", ORDER_ID).contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("(11) 91111-1111", "Outro Nome", null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recipientName").value("Outro Nome"));
    }

    // ------------------------------------------------------------------
    // Histórico: evento de criação completo pelo endpoint de eventos
    // ------------------------------------------------------------------

    @Test
    void eventoDeCriacaoInformaClienteCadastradoPeloEndpointDeEventos() throws Exception {
        authenticateAs("admin");
        when(customerService.resolveForOrder(eq(ORG), any(CustomerData.class)))
                .thenReturn(new CustomerResolution(null, "Pedro", "11144477735", null, null));

        mockMvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson("\"customer\": {\"name\": \"Pedro\", \"document\": \"111.444.777-35\"}")))
                .andExpect(status().isCreated());

        ArgumentCaptor<OrderEvent> captor = ArgumentCaptor.forClass(OrderEvent.class);
        verify(orderEventRepository).save(captor.capture());
        when(orderEventRepository.findAllByOrganizationIdAndOrderIdOrderByOccurredAtAsc(ORG, ORDER_ID))
                .thenReturn(List.of(captor.getValue()));

        mockMvc.perform(get("/api/v1/orders/{id}/events", ORDER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].eventType").value("order_created"))
                .andExpect(jsonPath("$[0].changes.customer.created").value(true))
                .andExpect(jsonPath("$[0].changes.customer.name").doesNotExist())
                .andExpect(jsonPath("$[0].changes.customer.document").doesNotExist());
    }

    private Order editableOrder(String status) {
        Order order = new Order();
        ReflectionTestUtils.setField(order, "id", ORDER_ID);
        order.setOrganizationId(ORG);
        order.setCustomerId(CUSTOMER_ID);
        order.setStatus(status);
        order.setSource("manual");
        order.setOrderNumber("PED-1");
        order.setShippingCost(new BigDecimal("0.00"));
        order.setDiscount(new BigDecimal("0.00"));
        order.setSubtotal(new BigDecimal("100.00"));
        order.setTotal(new BigDecimal("100.00"));
        order.setRecipientName("Maria");
        order.setRecipientPhone("(11) 91111-1111");
        order.setStreet("Rua Antiga");
        order.setCountryCode("BR");

        OrderItem item = new OrderItem();
        ReflectionTestUtils.setField(item, "id", ITEM_ID);
        item.setOrganizationId(ORG);
        item.setOrderId(ORDER_ID);
        item.setProductName("Cadeira");
        item.setDescription("Cadeira giratória");
        item.setUnit("UN");
        item.setQuantity(new BigDecimal("1"));
        item.setUnitPrice(new BigDecimal("100.00"));
        item.setDiscount(new BigDecimal("0.00"));
        item.setTotal(new BigDecimal("100.00"));
        item.setPosition(1);

        when(orderRepository.findForUpdate(ORG, ORDER_ID)).thenReturn(Optional.of(order));
        when(orderItemRepository.findAllByOrganizationIdAndOrderIdOrderByPositionAsc(ORG, ORDER_ID))
                .thenReturn(List.of(item));
        return order;
    }

    /** Corpo do PUT igual ao estado de editableOrder, mudando telefone, nome e observações. */
    private static String updateJson(String phone, String name, String notes) {
        return "{\"customerId\": \"" + CUSTOMER_ID + "\", \"orderNumber\": \"PED-1\", "
                + "\"shippingCost\": 0, \"discount\": 0, "
                + "\"recipientName\": \"" + name + "\", \"recipientPhone\": \"" + phone + "\", "
                + "\"street\": \"Rua Antiga\", \"countryCode\": \"BR\", "
                + "\"notes\": " + (notes == null ? "null" : "\"" + notes + "\"") + ", "
                + "\"items\": [{\"id\": \"" + ITEM_ID + "\", \"productName\": \"Cadeira\", "
                + "\"description\": \"Cadeira giratória\", \"unit\": \"UN\", "
                + "\"quantity\": 1, \"unitPrice\": 100.00, \"discount\": 0, \"position\": 1}]}";
    }

    private static String orderJson(String customerFields) {
        return "{" + customerFields + ", "
                + "\"recipientName\": \"Maria\", "
                + "\"items\": [{\"productName\": \"Cadeira\", \"quantity\": 1, \"unitPrice\": 100}]"
                + "}";
    }

    private static void authenticateAs(String role) {
        authenticateWith(USER.toString(), ORG.toString(), role);
    }

    private static void authenticateWith(String subject, String organizationId, String role) {
        Jwt.Builder builder = Jwt.withTokenValue("token")
                .header("alg", "none")
                .claim("role", role);

        if (subject != null) {
            builder.subject(subject);
        }

        if (organizationId != null) {
            builder.claim("organization_id", organizationId);
        }

        Jwt jwt = builder.build();

        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(
                jwt,
                List.of(new SimpleGrantedAuthority("ROLE_" + role.toUpperCase(Locale.ROOT))),
                jwt.getSubject()));
    }
}
