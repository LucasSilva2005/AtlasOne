package com.atlasone.api.order.service;

import com.atlasone.api.common.exception.BusinessConflictException;
import com.atlasone.api.common.exception.ResourceNotFoundException;
import com.atlasone.api.common.security.AuthenticatedUser;
import com.atlasone.api.customer.entity.Customer;
import com.atlasone.api.customer.dto.CustomerData;
import com.atlasone.api.customer.repository.CustomerRepository;
import com.atlasone.api.customer.service.CustomerResolution;
import com.atlasone.api.customer.service.CustomerService;
import com.atlasone.api.delivery.service.DeliveryQueryService;
import com.atlasone.api.delivery.service.OrderDeliverySummary;
import com.atlasone.api.order.dto.OrderEventResponse;
import com.atlasone.api.order.dto.OrderItemRequest;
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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@SuppressWarnings("unchecked")
class OrderServiceTest {

    private static final UUID ORG = UUID.randomUUID();
    private static final UUID OTHER_ORG = UUID.randomUUID();
    private static final UUID USER = UUID.randomUUID();
    private static final UUID ORDER_ID = UUID.randomUUID();
    private static final UUID CUSTOMER_ID = UUID.randomUUID();
    private static final UUID ITEM_A = UUID.randomUUID();
    private static final UUID ITEM_B = UUID.randomUUID();

    private static final AuthenticatedUser ADMIN = new AuthenticatedUser(USER, ORG, "admin");
    private static final AuthenticatedUser OPERATOR = new AuthenticatedUser(USER, ORG, "operator");
    private static final AuthenticatedUser DRIVER = new AuthenticatedUser(USER, ORG, "driver");

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OrderItemRepository orderItemRepository;

    @Mock
    private OrderEventRepository orderEventRepository;

    @Mock
    private CustomerRepository customerRepository;

    @Mock
    private DeliveryQueryService deliveryQueryService;

    @Mock
    private CustomerService customerService;

    @Mock
    private AppUserRepository appUserRepository;

    private OrderService service;
    private Order order;
    private List<OrderItem> items;

    @BeforeEach
    void setUp() {
        service = new OrderService(
                orderRepository,
                orderItemRepository,
                orderEventRepository,
                customerRepository,
                deliveryQueryService,
                customerService,
                appUserRepository);

        order = newOrder("pending", "manual");
        items = new ArrayList<>(List.of(
                newItem(ITEM_A, "Cadeira", "5", "100.00", 1),
                newItem(ITEM_B, "Mesa", "1", "500.00", 2)));

        Customer customer = mock(Customer.class);
        when(customer.getId()).thenReturn(CUSTOMER_ID);

        when(orderRepository.findForUpdate(ORG, ORDER_ID)).thenAnswer(invocation -> Optional.of(order));
        when(orderRepository.findByOrganizationIdAndId(ORG, ORDER_ID)).thenAnswer(invocation -> Optional.of(order));
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(orderItemRepository.findAllByOrganizationIdAndOrderIdOrderByPositionAsc(ORG, ORDER_ID))
                .thenAnswer(invocation -> items);
        when(orderItemRepository.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));
        when(customerRepository.findByOrganizationIdAndId(ORG, CUSTOMER_ID)).thenReturn(Optional.of(customer));
        when(deliveryQueryService.summarize(ORG, ORDER_ID)).thenReturn(OrderDeliverySummary.empty());
    }

    // ------------------------------------------------------------------
    // Pedido cancelado
    // ------------------------------------------------------------------

    @Nested
    class PedidoCancelado {

        @Test
        void naoPermiteEdicao() {
            order.setStatus("cancelled");

            assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID, requestFromCurrent().notes("nova").build()))
                    .isInstanceOf(BusinessConflictException.class)
                    .hasMessageContaining("cancelados");

            verify(orderRepository, never()).save(any());
            verify(orderEventRepository, never()).save(any());
        }

        @Test
        void naoPermiteNovaAlteracaoDeStatus() {
            order.setStatus("cancelled");

            assertThatThrownBy(() -> service.updateStatus(ADMIN, ORDER_ID, status("pending", null)))
                    .isInstanceOf(BusinessConflictException.class);

            verify(orderRepository, never()).save(any());
        }
    }

    // ------------------------------------------------------------------
    // Produtos e quantidades por status
    // ------------------------------------------------------------------

    @Nested
    class ProdutosPorStatus {

        @Test
        void recebidoPermiteAlterarQuantidadeERecalculaTotais() {
            OrderResponse response = service.update(
                    ADMIN, ORDER_ID, requestFromCurrent().quantity(ITEM_A, "3").build());

            assertThat(itemById(ITEM_A).getQuantity()).isEqualByComparingTo("3");
            assertThat(response.subtotal()).isEqualByComparingTo("800.00");
            assertThat(response.total()).isEqualByComparingTo("800.00");

            Map<String, Object> metadata = capturedEvent().getMetadata();
            assertThat(metadata).containsEntry("user_id", USER.toString());
            assertThat(changes(metadata)).containsKey("items");
        }

        @Test
        void recebidoPermiteIncluirERemoverProdutoSemDistribuicao() {
            OrderRequest request = requestFromCurrent()
                    .removeItem(ITEM_B)
                    .addItem("Banco", "2", "50.00")
                    .build();

            service.update(OPERATOR, ORDER_ID, request);

            verify(orderItemRepository).deleteAll(List.of(items.get(1)));
        }

        @Test
        void emSeparacaoBloqueiaAlteracaoDeQuantidade() {
            order.setStatus("picking");

            assertThatThrownBy(() -> service.update(
                    ADMIN, ORDER_ID, requestFromCurrent().quantity(ITEM_A, "4").build()))
                    .isInstanceOf(BusinessConflictException.class)
                    .hasMessageContaining("produtos e quantidades");

            verify(orderItemRepository, never()).saveAll(anyList());
            verify(orderRepository, never()).save(any());
        }

        @Test
        void emSeparacaoBloqueiaInclusaoDeProduto() {
            order.setStatus("picking");

            assertThatThrownBy(() -> service.update(
                    ADMIN, ORDER_ID, requestFromCurrent().addItem("Banco", "1", "10.00").build()))
                    .isInstanceOf(BusinessConflictException.class);
        }

        @Test
        void prontoParaEnvioBloqueiaRemocaoDeProduto() {
            order.setStatus("ready");

            assertThatThrownBy(() -> service.update(
                    ADMIN, ORDER_ID, requestFromCurrent().removeItem(ITEM_B).build()))
                    .isInstanceOf(BusinessConflictException.class);

            verify(orderItemRepository, never()).deleteAll(any());
        }

        @Test
        void emSeparacaoBloqueiaAlteracaoDeValores() {
            order.setStatus("picking");

            assertThatThrownBy(() -> service.update(
                    ADMIN, ORDER_ID, requestFromCurrent().shippingCost("30.00").build()))
                    .isInstanceOf(BusinessConflictException.class)
                    .hasMessageContaining("valores");
        }

        @Test
        void emSeparacaoPermiteCorrecaoDeEnderecoERegistraNoHistorico() {
            order.setStatus("picking");

            service.update(ADMIN, ORDER_ID, requestFromCurrent().street("Rua Nova").build());

            assertThat(order.getStreet()).isEqualTo("Rua Nova");

            OrderEvent event = capturedEvent();
            assertThat(event.getEventType()).isEqualTo("order_updated");
            assertThat(event.getOrganizationId()).isEqualTo(ORG);
            assertThat(event.getMetadata()).containsEntry("user_id", USER.toString());
            assertThat(event.getMetadata()).containsEntry("status", "picking");
            assertThat(changes(event.getMetadata()))
                    .containsEntry("recipient", Map.of("fields", List.of("address")))
                    .doesNotContainKey("street");
            assertThat(event.getMetadata().toString()).doesNotContain("Rua Antiga", "Rua Nova");
        }

        @Test
        void prontoParaEnvioPermiteCorrecaoDeContato() {
            order.setStatus("ready");

            service.update(ADMIN, ORDER_ID, requestFromCurrent().recipientPhone("(11) 90000-0000").build());

            assertThat(order.getRecipientPhone()).isEqualTo("(11) 90000-0000");
        }

        @Test
        void pedidoImportadoPreservaProdutosMesmoRecebido() {
            order.setSource("bling");

            assertThatThrownBy(() -> service.update(
                    ADMIN, ORDER_ID, requestFromCurrent().source("bling").quantity(ITEM_A, "2").build()))
                    .isInstanceOf(BusinessConflictException.class)
                    .hasMessageContaining("importados");
        }

        @Test
        void origemDoPedidoNaoPodeSerAlterada() {
            assertThatThrownBy(() -> service.update(
                    ADMIN, ORDER_ID, requestFromCurrent().source("bling").build()))
                    .isInstanceOf(BusinessConflictException.class)
                    .hasMessageContaining("origem");
        }

        @Test
        void itemDeOutroPedidoEhRecusado() {
            OrderRequest request = requestFromCurrent().replaceItemId(ITEM_B, UUID.randomUUID()).build();

            assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID, request))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("não pertence");
        }

        @Test
        void semAlteracoesNaoGravaNemRegistraEvento() {
            service.update(ADMIN, ORDER_ID, requestFromCurrent().build());

            verify(orderRepository, never()).save(any());
            verify(orderEventRepository, never()).save(any());
        }
    }

    // ------------------------------------------------------------------
    // Status e histórico
    // ------------------------------------------------------------------

    @Nested
    class StatusEHistorico {

        @Test
        void cancelamentoSemMotivoEhRecusadoAntesDeTocarNoPedido() {
            assertThatThrownBy(() -> service.updateStatus(ADMIN, ORDER_ID, status("cancelled", "   ")))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("motivo");

            verify(orderRepository, never()).findForUpdate(any(), any());
            verify(orderRepository, never()).save(any());
        }

        @Test
        void registraUsuarioOrganizacaoStatusEMotivo() {
            service.updateStatus(OPERATOR, ORDER_ID, status("cancelled", "Cliente desistiu"));

            assertThat(order.getStatus()).isEqualTo("cancelled");

            OrderEvent event = capturedEvent();
            assertThat(event.getEventType()).isEqualTo("order_status_changed");
            assertThat(event.getOrganizationId()).isEqualTo(ORG);
            assertThat(event.getOrderId()).isEqualTo(ORDER_ID);
            assertThat(event.getDescription()).isEqualTo("Cliente desistiu");
            assertThat(event.getMetadata())
                    .containsEntry("user_id", USER.toString())
                    .containsEntry("from", "pending")
                    .containsEntry("to", "cancelled")
                    .containsEntry("reason", "Cliente desistiu");
        }

        @Test
        void naoApagaEventosAnteriores() {
            service.updateStatus(ADMIN, ORDER_ID, status("picking", null));

            verify(orderEventRepository, never()).delete(any());
            verify(orderEventRepository, never()).deleteAll(any());
            verify(orderEventRepository, never()).deleteAll();
        }

        @Test
        void statusDesconhecidoBloqueiaAlteracoes() {
            order.setStatus("shipped");

            assertThatThrownBy(() -> service.updateStatus(ADMIN, ORDER_ID, status("picking", null)))
                    .isInstanceOf(BusinessConflictException.class)
                    .hasMessageContaining("não reconhecido");

            assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID, requestFromCurrent().notes("x").build()))
                    .isInstanceOf(BusinessConflictException.class);
        }
    }

    // ------------------------------------------------------------------
    // Concorrência
    // ------------------------------------------------------------------

    @Nested
    class Concorrencia {

        @Test
        void edicaoUsaLeituraComBloqueio() {
            service.update(ADMIN, ORDER_ID, requestFromCurrent().notes("nova").build());

            verify(orderRepository).findForUpdate(ORG, ORDER_ID);
            verify(orderRepository, never()).findByOrganizationIdAndId(any(), any());
        }

        @Test
        void alteracaoDeStatusUsaLeituraComBloqueio() {
            service.updateStatus(ADMIN, ORDER_ID, status("picking", null));

            verify(orderRepository).findForUpdate(ORG, ORDER_ID);
            verify(orderRepository, never()).findByOrganizationIdAndId(any(), any());
        }

        /**
         * Simula a ordem imposta pelo SELECT ... FOR UPDATE: o cancelamento confirma primeiro
         * e a edição, que estava aguardando o bloqueio, lê o pedido já cancelado e é recusada,
         * em vez de gravar o status antigo por cima.
         */
        @Test
        void edicaoQueAguardouOBloqueioNaoDesfazCancelamento() {
            service.updateStatus(ADMIN, ORDER_ID, status("cancelled", "Pedido duplicado"));

            assertThatThrownBy(() -> service.update(
                    ADMIN, ORDER_ID, requestFromCurrent().notes("edição concorrente").build()))
                    .isInstanceOf(BusinessConflictException.class);

            assertThat(order.getStatus()).isEqualTo("cancelled");
            assertThat(order.getNotes()).isNull();
        }

        @Test
        void segundaMudancaDeStatusConcorrenteEhValidadaContraOEstadoConfirmado() {
            order.setStatus("picking");

            service.updateStatus(ADMIN, ORDER_ID, status("cancelled", "Sem estoque"));

            assertThatThrownBy(() -> service.updateStatus(ADMIN, ORDER_ID, status("ready", null)))
                    .isInstanceOf(BusinessConflictException.class);

            assertThat(order.getStatus()).isEqualTo("cancelled");
        }
    }

    // ------------------------------------------------------------------
    // Isolamento entre organizações
    // ------------------------------------------------------------------

    @Nested
    class IsolamentoEntreOrganizacoes {

        private final AuthenticatedUser outraEmpresa = new AuthenticatedUser(USER, OTHER_ORG, "admin");

        @Test
        void naoEditaPedidoDeOutraOrganizacao() {
            when(orderRepository.findForUpdate(OTHER_ORG, ORDER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.update(outraEmpresa, ORDER_ID, requestFromCurrent().build()))
                    .isInstanceOf(ResourceNotFoundException.class);

            verify(orderRepository, never()).findForUpdate(eq(ORG), any());
            verify(orderRepository, never()).save(any());
        }

        @Test
        void naoAlteraStatusDePedidoDeOutraOrganizacao() {
            when(orderRepository.findForUpdate(OTHER_ORG, ORDER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.updateStatus(outraEmpresa, ORDER_ID, status("picking", null)))
                    .isInstanceOf(ResourceNotFoundException.class);

            verify(orderRepository, never()).save(any());
            verify(orderEventRepository, never()).save(any());
        }

        @Test
        void naoListaHistoricoDePedidoDeOutraOrganizacao() {
            when(orderRepository.findByOrganizationIdAndId(OTHER_ORG, ORDER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.findEvents(outraEmpresa, ORDER_ID))
                    .isInstanceOf(ResourceNotFoundException.class);

            verify(orderEventRepository, never())
                    .findAllByOrganizationIdAndOrderIdOrderByOccurredAtAsc(any(), any());
        }
    }

    // ------------------------------------------------------------------
    // Permissões
    // ------------------------------------------------------------------

    @Nested
    class Permissoes {

        @Test
        void motoristaNaoEditaPedido() {
            assertThatThrownBy(() -> service.update(DRIVER, ORDER_ID, requestFromCurrent().notes("x").build()))
                    .isInstanceOf(AccessDeniedException.class);

            verifyNoInteractions(orderRepository, orderItemRepository, orderEventRepository);
        }

        @Test
        void motoristaNaoCancelaPedido() {
            assertThatThrownBy(() -> service.updateStatus(DRIVER, ORDER_ID, status("cancelled", "teste")))
                    .isInstanceOf(AccessDeniedException.class);

            verifyNoInteractions(orderRepository, orderEventRepository);
        }

        @Test
        void perfilDesconhecidoNaoAlteraStatus() {
            AuthenticatedUser semPerfil = new AuthenticatedUser(USER, ORG, null);

            assertThatThrownBy(() -> service.updateStatus(semPerfil, ORDER_ID, status("picking", null)))
                    .isInstanceOf(AccessDeniedException.class);
        }

        @Test
        void motoristaNaoListaPedidos() {
            assertThatThrownBy(() -> service.findAll(DRIVER)).isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(orderRepository, orderItemRepository);
        }

        @Test
        void motoristaNaoConsultaPedido() {
            assertThatThrownBy(() -> service.findById(DRIVER, ORDER_ID)).isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(orderRepository, orderItemRepository);
        }

        @Test
        void motoristaNaoConsultaHistorico() {
            assertThatThrownBy(() -> service.findEvents(DRIVER, ORDER_ID)).isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(orderRepository, orderEventRepository, appUserRepository);
        }

        @Test
        void administradorEOperadorConsultamPedidos() {
            assertThat(service.findById(ADMIN, ORDER_ID).id()).isEqualTo(ORDER_ID);
            assertThat(service.findById(OPERATOR, ORDER_ID).id()).isEqualTo(ORDER_ID);
        }

        @Test
        void listagemUsaSomenteAOrganizacaoDoUsuario() {
            service.findAll(OPERATOR);

            verify(orderRepository).findAllByOrganizationIdOrderByCreatedAtDesc(ORG);
            verify(orderRepository, never()).findAllByOrganizationIdOrderByCreatedAtDesc(OTHER_ORG);
        }

        @Test
        void operadorAlteraStatus() {
            service.updateStatus(OPERATOR, ORDER_ID, status("picking", null));

            assertThat(order.getStatus()).isEqualTo("picking");
        }
    }

    // ------------------------------------------------------------------
    // Entregas vinculadas
    // ------------------------------------------------------------------

    @Nested
    class EntregasVinculadas {

        @Test
        void naoCancelaComEntregaEmRota() {
            withDeliveries(List.of("in_route"), Map.of());

            assertThatThrownBy(() -> service.updateStatus(ADMIN, ORDER_ID, status("cancelled", "Desistência")))
                    .isInstanceOf(BusinessConflictException.class)
                    .hasMessageContaining("em rota ou concluídas");

            assertThat(order.getStatus()).isEqualTo("pending");
        }

        @Test
        void naoCancelaComEntregaConcluida() {
            withDeliveries(List.of("delivered", "cancelled"), Map.of());

            assertThatThrownBy(() -> service.updateStatus(ADMIN, ORDER_ID, status("cancelled", "Desistência")))
                    .isInstanceOf(BusinessConflictException.class);
        }

        @Test
        void naoCancelaAutomaticamenteEntregasDisponiveisOuAceitas() {
            withDeliveries(List.of("available", "accepted"), Map.of());

            assertThatThrownBy(() -> service.updateStatus(ADMIN, ORDER_ID, status("cancelled", "Desistência")))
                    .isInstanceOf(BusinessConflictException.class)
                    .hasMessageContaining("Cancele as entregas");

            assertThat(order.getStatus()).isEqualTo("pending");
            verify(orderRepository, never()).save(any());
        }

        @Test
        void cancelaQuandoTodasAsEntregasJaForamCanceladas() {
            withDeliveries(List.of("cancelled"), Map.of());

            service.updateStatus(ADMIN, ORDER_ID, status("cancelled", "Desistência"));

            assertThat(order.getStatus()).isEqualTo("cancelled");
        }

        @Test
        void naoVoltaEtapaComEntregaAtiva() {
            order.setStatus("ready");
            withDeliveries(List.of("available"), Map.of());

            assertThatThrownBy(() -> service.updateStatus(ADMIN, ORDER_ID, status("picking", null)))
                    .isInstanceOf(BusinessConflictException.class)
                    .hasMessageContaining("não pode voltar");
        }

        @Test
        void avancaEtapaComEntregaAtiva() {
            order.setStatus("picking");
            withDeliveries(List.of("available"), Map.of());

            service.updateStatus(ADMIN, ORDER_ID, status("ready", null));

            assertThat(order.getStatus()).isEqualTo("ready");
        }

        @Test
        void bloqueiaAlteracaoDeEnderecoComEntregaAtiva() {
            order.setStatus("ready");
            withDeliveries(List.of("accepted"), Map.of());

            assertThatThrownBy(() -> service.update(
                    ADMIN, ORDER_ID, requestFromCurrent().street("Rua Nova").build()))
                    .isInstanceOf(BusinessConflictException.class)
                    .hasMessageContaining("entregas vinculadas");

            assertThat(order.getStreet()).isEqualTo("Rua Antiga");
        }

        @Test
        void permiteAlterarObservacoesComEntregaAtiva() {
            order.setStatus("ready");
            withDeliveries(List.of("in_route"), Map.of());

            service.update(ADMIN, ORDER_ID, requestFromCurrent().notes("Portão azul").build());

            assertThat(order.getNotes()).isEqualTo("Portão azul");
        }
    }

    // ------------------------------------------------------------------
    // Quantidades já distribuídas
    // ------------------------------------------------------------------

    @Nested
    class QuantidadesDistribuidas {

        @BeforeEach
        void distribuiTresCadeiras() {
            withDeliveries(List.of("cancelled"), Map.of(ITEM_A, new BigDecimal("3.000")));
        }

        @Test
        void naoReduzQuantidadeAbaixoDoDistribuido() {
            assertThatThrownBy(() -> service.update(
                    ADMIN, ORDER_ID, requestFromCurrent().quantity(ITEM_A, "2").build()))
                    .isInstanceOf(BusinessConflictException.class)
                    .hasMessageContaining("abaixo do já distribuído");

            assertThat(itemById(ITEM_A).getQuantity()).isEqualByComparingTo("5");
        }

        @Test
        void permiteReduzirAteOLimiteDistribuido() {
            service.update(ADMIN, ORDER_ID, requestFromCurrent().quantity(ITEM_A, "3").build());

            assertThat(itemById(ITEM_A).getQuantity()).isEqualByComparingTo("3");
        }

        @Test
        void naoRemoveProdutoDistribuido() {
            assertThatThrownBy(() -> service.update(
                    ADMIN, ORDER_ID, requestFromCurrent().removeItem(ITEM_A).build()))
                    .isInstanceOf(BusinessConflictException.class)
                    .hasMessageContaining("não pode ser removido");

            verify(orderItemRepository, never()).deleteAll(any());
        }

        @Test
        void naoTrocaProdutoDistribuido() {
            assertThatThrownBy(() -> service.update(
                    ADMIN, ORDER_ID, requestFromCurrent().productName(ITEM_A, "Poltrona").build()))
                    .isInstanceOf(BusinessConflictException.class)
                    .hasMessageContaining("não pode ser trocado");
        }

        @Test
        void mantemOIdDoItemAoEditar() {
            service.update(ADMIN, ORDER_ID, requestFromCurrent().quantity(ITEM_A, "4").build());

            @SuppressWarnings("unchecked")
            ArgumentCaptor<List<OrderItem>> saved = ArgumentCaptor.forClass(List.class);
            verify(orderItemRepository).saveAll(saved.capture());

            assertThat(saved.getValue()).extracting(OrderItem::getId).contains(ITEM_A, ITEM_B);
            verify(orderItemRepository, never()).deleteAll(any());
            verify(orderItemRepository, never()).deleteAllByOrganizationIdAndOrderId(any(), any());
        }
    }

    // ------------------------------------------------------------------
    // Criação de pedidos
    // ------------------------------------------------------------------

    @Nested
    class CriacaoDePedidos {

        @Test
        void motoristaNaoCriaPedido() {
            assertThatThrownBy(() -> service.create(DRIVER, requestFromCurrent().build()))
                    .isInstanceOf(AccessDeniedException.class);

            verifyNoInteractions(orderRepository, orderItemRepository, orderEventRepository, customerService);
        }

        @Test
        void administradorCriaPedido() {
            service.create(ADMIN, requestFromCurrent().build());

            verify(orderRepository).save(any(Order.class));
        }

        @Test
        void operadorCriaPedido() {
            service.create(OPERATOR, requestFromCurrent().build());

            verify(orderRepository).save(any(Order.class));
        }

        @Test
        void criaPedidoNaOrganizacaoDoUsuario() {
            AuthenticatedUser outraEmpresa = new AuthenticatedUser(USER, OTHER_ORG, "operator");
            when(customerRepository.findByOrganizationIdAndId(OTHER_ORG, CUSTOMER_ID))
                    .thenReturn(Optional.empty());

            // O cliente da organização ORG não é encontrado pela outra organização.
            assertThatThrownBy(() -> service.create(outraEmpresa, requestFromCurrent().build()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Cliente não encontrado");

            verify(orderRepository, never()).save(any());
        }

        @Test
        void recusaCustomerECustomerIdJuntos() {
            // requestFromCurrent() já envia customerId; o bloco customer é acrescentado.
            OrderRequest ambigua = requestFromCurrent()
                    .customer("Maria", "123.456.789-09", null, null)
                    .build();

            assertThatThrownBy(() -> service.create(ADMIN, ambigua))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("customerId")
                    .hasMessageContaining("customer");

            verifyNoInteractions(customerService, orderRepository, orderItemRepository, orderEventRepository);
            verify(customerRepository, never()).findByOrganizationIdAndId(any(), any());
        }

        @Test
        void somenteCustomerIdContinuaFuncionando() {
            service.create(ADMIN, requestFromCurrent().build());

            assertThat(savedOrder().getCustomerId()).isEqualTo(CUSTOMER_ID);
            verifyNoInteractions(customerService);
        }

        @Test
        void somenteCustomerContinuaFuncionando() {
            CustomerResolution novo = resolution(null, "Pedro", null, null, null);
            when(customerService.resolveForOrder(eq(ORG), any())).thenReturn(novo);
            when(customerService.applyForOrder(ORG, novo)).thenReturn(customerWithId(CUSTOMER_ID));

            service.create(ADMIN, requestFromCurrent().withoutCustomerId().customer("Pedro", null, null, null).build());

            verify(customerService).applyForOrder(ORG, novo);
            assertThat(savedOrder().getCustomerId()).isEqualTo(CUSTOMER_ID);
        }

        @Test
        void documentoExistenteAssociaClienteSemAlterarCadastro() {
            Customer existente = customerWithId(CUSTOMER_ID);
            CustomerResolution vinculo = resolution(existente, "Maria Recebedora", "12345678909", "(11) 97777-7777", null);
            when(customerService.resolveForOrder(eq(ORG), any())).thenReturn(vinculo);
            when(customerService.applyForOrder(ORG, vinculo)).thenReturn(existente);

            service.create(ADMIN, requestFromCurrent().withoutCustomerId()
                    .customer("Maria Recebedora", "123.456.789-09", "(11) 97777-7777", null)
                    .build());

            Order saved = savedOrder();
            assertThat(saved.getCustomerId()).isEqualTo(CUSTOMER_ID);
            // O snapshot usa os dados enviados no pedido; o cadastro continua o mesmo.
            assertThat(saved.getRecipientName()).isEqualTo("Maria");
            assertThat(existente.getName()).isEqualTo("Maria");
            assertThat(existente.getPhone()).isNull();

            Map<String, Object> metadata = capturedEvent().getMetadata();
            assertThat(changes(metadata)).containsEntry("customer", Map.of("created", false));
            assertThat(metadata.toString()).doesNotContain("12345678909", "97777");
        }

        @Test
        void clienteNovoEhCriadoESnapshotRecebeOsDadosInformados() {
            CustomerResolution novo = resolution(null, "Pedro Novo", "11144477735", "(11) 95555-5555", "pedro@email.com");
            when(customerService.resolveForOrder(eq(ORG), any())).thenReturn(novo);
            when(customerService.applyForOrder(ORG, novo)).thenReturn(customerWithId(CUSTOMER_ID));

            // Destinatário sem nome/documento/contato no pedido: vem dos dados do cliente novo.
            service.create(ADMIN, requestFromCurrent().withoutCustomerId()
                    .recipient(null, null, null, null)
                    .customer("Pedro Novo", "111.444.777-35", "(11) 95555-5555", "pedro@email.com")
                    .build());

            verify(customerService).applyForOrder(ORG, novo);

            Order saved = savedOrder();
            assertThat(saved.getCustomerId()).isEqualTo(CUSTOMER_ID);
            assertThat(saved.getRecipientName()).isEqualTo("Pedro Novo");
            assertThat(saved.getRecipientDocument()).isEqualTo("11144477735");
            assertThat(saved.getRecipientPhone()).isEqualTo("(11) 95555-5555");
            assertThat(saved.getRecipientEmail()).isEqualTo("pedro@email.com");
            assertThat(changes(capturedEvent().getMetadata())).containsEntry("customer", Map.of("created", true));
        }

        @Test
        void documentoAlfanumericoDoDestinatarioEhPreservado() {
            service.create(ADMIN, requestFromCurrent().recipientDocument("12.abc.345/01de-35").build());

            assertThat(savedOrder().getRecipientDocument()).isEqualTo("12ABC34501DE35");
        }

        @Test
        void documentoInvalidoDoDestinatarioEhRecusado() {
            assertThatThrownBy(() -> service.create(ADMIN, requestFromCurrent()
                    .recipientDocument("12.ABC.345/01DE-99").build()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("CNPJ inválido");

            verify(orderRepository, never()).save(any());
        }

        @Test
        void documentoValidoComMascaraDoClienteEhCopiadoNormalizado() {
            Customer cliente = customerWithId(CUSTOMER_ID);
            cliente.setDocument("111.444.777-35");
            when(customerRepository.findByOrganizationIdAndId(ORG, CUSTOMER_ID)).thenReturn(Optional.of(cliente));

            service.create(ADMIN, requestFromCurrent().recipientDocument(null).build());

            assertThat(savedOrder().getRecipientDocument()).isEqualTo("11144477735");
            assertThat(cliente.getDocument()).isEqualTo("111.444.777-35");
        }

        @Test
        void documentoLegadoInvalidoDoClienteNaoEhCopiadoENaoImpedeOPedido() {
            Customer cliente = customerWithId(CUSTOMER_ID);
            cliente.setDocument("123.456.789-00");
            when(customerRepository.findByOrganizationIdAndId(ORG, CUSTOMER_ID)).thenReturn(Optional.of(cliente));

            service.create(ADMIN, requestFromCurrent().recipientDocument(null).build());

            Order saved = savedOrder();
            assertThat(saved.getRecipientDocument()).isNull();
            assertThat(saved.getCustomerId()).isEqualTo(CUSTOMER_ID);
            // O cadastro do cliente não é alterado.
            assertThat(cliente.getDocument()).isEqualTo("123.456.789-00");
        }

        @Test
        void documentoInformadoNoPedidoTemPrioridadeSobreODoCliente() {
            Customer cliente = customerWithId(CUSTOMER_ID);
            cliente.setDocument("123.456.789-00");
            when(customerRepository.findByOrganizationIdAndId(ORG, CUSTOMER_ID)).thenReturn(Optional.of(cliente));

            service.create(ADMIN, requestFromCurrent().recipientDocument("529.982.247-25").build());

            assertThat(savedOrder().getRecipientDocument()).isEqualTo("52998224725");
        }

        @Test
        void documentoInvalidoInformadoNoPedidoContinuaRecusadoMesmoComClienteValido() {
            Customer cliente = customerWithId(CUSTOMER_ID);
            cliente.setDocument("111.444.777-35");
            when(customerRepository.findByOrganizationIdAndId(ORG, CUSTOMER_ID)).thenReturn(Optional.of(cliente));

            assertThatThrownBy(() -> service.create(ADMIN,
                    requestFromCurrent().recipientDocument("111.444.777-00").build()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("CPF inválido");

            verify(orderRepository, never()).save(any());
        }

        @Test
        void falhaNaValidacaoDoPedidoNaoGravaCliente() {
            CustomerResolution novo = resolution(null, "Maria", null, null, null);
            when(customerService.resolveForOrder(eq(ORG), any())).thenReturn(novo);

            // Desconto maior que o valor do pedido: o pedido é recusado.
            OrderRequest request = requestFromCurrent().withoutCustomerId()
                    .customer("Maria", null, null, null)
                    .discount("999999.00")
                    .build();

            assertThatThrownBy(() -> service.create(ADMIN, request))
                    .isInstanceOf(IllegalArgumentException.class);

            verify(customerService, never()).applyForOrder(any(), any());
            verify(orderRepository, never()).save(any());
        }

        @Test
        void falhaAoGravarOPedidoPropagaErroNaMesmaTransacaoDoCliente() {
            CustomerResolution novo = resolution(null, "Maria", null, null, null);
            when(customerService.resolveForOrder(eq(ORG), any())).thenReturn(novo);
            when(customerService.applyForOrder(ORG, novo)).thenReturn(customerWithId(CUSTOMER_ID));
            when(orderRepository.save(any(Order.class))).thenThrow(new IllegalStateException("falha ao gravar"));

            assertThatThrownBy(() -> service.create(ADMIN, requestFromCurrent().withoutCustomerId()
                    .customer("Maria", null, null, null).build()))
                    .isInstanceOf(IllegalStateException.class);

            verify(orderItemRepository, never()).saveAll(anyList());
            verify(orderEventRepository, never()).save(any());
        }

        /**
         * A exceção acima só desfaz o cliente criado se as duas gravações estiverem na mesma
         * transação: OrderService é transacional e CustomerService.applyForOrder participa
         * da transação de quem chama (propagação REQUIRED, sem REQUIRES_NEW).
         */
        @Test
        void clienteEPedidoCompartilhamATransacao() throws NoSuchMethodException {
            Transactional orderTx = OrderService.class.getAnnotation(Transactional.class);
            assertThat(orderTx).isNotNull();
            assertThat(orderTx.propagation()).isEqualTo(Propagation.REQUIRED);
            assertThat(orderTx.readOnly()).isFalse();

            Transactional customerTx = CustomerService.class.getAnnotation(Transactional.class);
            assertThat(customerTx.propagation()).isEqualTo(Propagation.REQUIRED);
            assertThat(CustomerService.class
                    .getMethod("applyForOrder", UUID.class, CustomerResolution.class)
                    .getAnnotation(Transactional.class)).isNull();
            assertThat(OrderService.class
                    .getMethod("create", AuthenticatedUser.class, OrderRequest.class)
                    .getAnnotation(Transactional.class)).isNull();
        }
    }

    // ------------------------------------------------------------------
    // Snapshot do destinatário x cadastro do cliente
    // ------------------------------------------------------------------

    @Nested
    class SnapshotDoDestinatario {

        @Test
        void alterarNomeTelefoneEEmailNaoAlteraOCliente() {
            service.update(ADMIN, ORDER_ID, requestFromCurrent()
                    .recipient("Maria Recebedora", null, "(11) 90000-0000", "recebe@email.com")
                    .build());

            assertThat(order.getRecipientName()).isEqualTo("Maria Recebedora");
            assertThat(order.getRecipientPhone()).isEqualTo("(11) 90000-0000");
            assertThat(order.getRecipientEmail()).isEqualTo("recebe@email.com");
            assertThat(order.getCustomerId()).isEqualTo(CUSTOMER_ID);

            verifyNoInteractions(customerService);
            verify(customerRepository, never()).save(any());
            verify(customerRepository, never()).saveAndFlush(any());
        }

        @Test
        void alterarEnderecoNaoAlteraOCadastro() {
            service.update(ADMIN, ORDER_ID, requestFromCurrent().street("Rua Nova").build());

            assertThat(order.getStreet()).isEqualTo("Rua Nova");
            verifyNoInteractions(customerService);
            verify(customerRepository, never()).save(any());
            verify(customerRepository, never()).saveAndFlush(any());
        }

        @Test
        void historicoRegistraSomenteNomesDosCamposPessoais() {
            service.update(ADMIN, ORDER_ID, requestFromCurrent()
                    .recipient("Ana", "52998224725", "(11) 90000-0000", "ana@email.com")
                    .street("Rua Nova")
                    .notes("Entregar à tarde")
                    .build());

            Map<String, Object> metadata = capturedEvent().getMetadata();
            assertThat(changes(metadata))
                    .containsEntry("recipient",
                            Map.of("fields", List.of("name", "document", "phone", "email", "address")));
            // Observações não são dados pessoais do destinatário: mantêm valor anterior e novo.
            assertThat((Map<String, Object>) changes(metadata).get("notes"))
                    .containsEntry("from", null)
                    .containsEntry("to", "Entregar à tarde");
            assertThat(metadata.toString())
                    .doesNotContain("Ana", "52998224725", "90000", "ana@email.com", "Rua Nova", "Maria");
        }

        @Test
        void edicaoMantemOVinculoComOCliente() {
            service.update(ADMIN, ORDER_ID, requestFromCurrent()
                    .recipientDocument("529.982.247-25")
                    .build());

            assertThat(order.getCustomerId()).isEqualTo(CUSTOMER_ID);
            assertThat(order.getRecipientDocument()).isEqualTo("52998224725");
            assertThat(changes(capturedEvent().getMetadata())).doesNotContainKey("customer_id");
        }

        @Test
        void edicaoNaoAceitaDadosDeCadastroDoCliente() {
            assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID, requestFromCurrent()
                    .customer("Maria", null, "(11) 98888-8888", null)
                    .build()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("cadastro do cliente");

            verifyNoInteractions(customerService);
            verify(orderRepository, never()).save(any());
        }

        @Test
        void documentoInvalidoNaEdicaoEhRecusado() {
            assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID, requestFromCurrent()
                    .recipientDocument("123.456.789-00").build()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("CPF inválido");

            verify(orderRepository, never()).save(any());
        }

        @Test
        void motoristaNaoAlteraDestinatario() {
            assertThatThrownBy(() -> service.update(DRIVER, ORDER_ID, requestFromCurrent()
                    .recipientPhone("(11) 98888-8888")
                    .build()))
                    .isInstanceOf(AccessDeniedException.class);

            verifyNoInteractions(customerService, orderRepository);
        }
    }

    // ------------------------------------------------------------------
    // Pedidos importados: dados do destinatário imutáveis
    // ------------------------------------------------------------------

    @Nested
    class PedidoImportado {

        @BeforeEach
        void importado() {
            order.setSource("bling");
            order.setExternalOrderId("BL-1");
            order.setRecipientDocument("12ABC34501DE35");
        }

        @Test
        void naoAlteraNomeDocumentoContatoNemEndereco() {
            List<RequestBuilder> tentativas = List.of(
                    importedRequest().recipient("Outro Nome", "12ABC34501DE35", "(11) 91111-1111", null),
                    importedRequest().recipientDocument("11.222.333/0001-81"),
                    importedRequest().recipientPhone("(11) 90000-0000"),
                    importedRequest().recipient("Maria", "12ABC34501DE35", "(11) 91111-1111", "x@email.com"),
                    importedRequest().street("Rua Nova"));

            for (RequestBuilder tentativa : tentativas) {
                assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID, tentativa.build()))
                        .isInstanceOf(BusinessConflictException.class)
                        .hasMessageContaining("importado");
            }

            assertThat(order.getRecipientName()).isEqualTo("Maria");
            assertThat(order.getRecipientDocument()).isEqualTo("12ABC34501DE35");
            assertThat(order.getStreet()).isEqualTo("Rua Antiga");
            verify(orderRepository, never()).save(any());
        }

        @Test
        void bloqueioValeEmQualquerStatusEditavel() {
            for (String status : List.of("pending", "picking", "ready")) {
                order.setStatus(status);

                assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID, importedRequest().street("Rua Nova").build()))
                        .isInstanceOf(BusinessConflictException.class);
            }
        }

        @Test
        void permiteAlterarObservacoes() {
            service.update(ADMIN, ORDER_ID, importedRequest().notes("Ligar antes").build());

            assertThat(order.getNotes()).isEqualTo("Ligar antes");
            assertThat(order.getRecipientDocument()).isEqualTo("12ABC34501DE35");
        }

        private RequestBuilder importedRequest() {
            return requestFromCurrent().source("bling").externalOrderId("BL-1");
        }
    }

    // ------------------------------------------------------------------
    // Exibição do histórico
    // ------------------------------------------------------------------

    @Nested
    class ExibicaoDoHistorico {

        @Test
        void mostraNomeDoResponsavelDaMesmaOrganizacao() {
            OrderEvent event = statusEvent(USER.toString());
            AppUser user = mock(AppUser.class);
            when(user.getId()).thenReturn(USER);
            when(user.getName()).thenReturn("Ana Operadora");

            when(orderEventRepository.findAllByOrganizationIdAndOrderIdOrderByOccurredAtAsc(ORG, ORDER_ID))
                    .thenReturn(List.of(event));
            when(appUserRepository.findAllByOrganizationIdAndIdIn(eq(ORG), any())).thenReturn(List.of(user));

            OrderEventResponse response = service.findEvents(ADMIN, ORDER_ID).get(0);

            assertThat(response.performedBy().userId()).isEqualTo(USER);
            assertThat(response.performedBy().name()).isEqualTo("Ana Operadora");
            assertThat(response.statusFrom()).isEqualTo("pending");
            assertThat(response.statusTo()).isEqualTo("cancelled");
        }

        @Test
        void semNomeDisponivelMantemIdentificadorCompleto() {
            when(orderEventRepository.findAllByOrganizationIdAndOrderIdOrderByOccurredAtAsc(ORG, ORDER_ID))
                    .thenReturn(List.of(statusEvent(USER.toString())));
            when(appUserRepository.findAllByOrganizationIdAndIdIn(eq(ORG), any())).thenReturn(List.of());

            OrderEventResponse response = service.findEvents(ADMIN, ORDER_ID).get(0);

            assertThat(response.performedBy().userId()).isEqualTo(USER);
            assertThat(response.performedBy().name()).isNull();
        }

        @Test
        void naoExpoeIdentificadoresInternosDeCliente() {
            OrderEvent event = new OrderEvent();
            event.setMetadata(new java.util.HashMap<>(Map.of(
                    "user_id", USER.toString(),
                    "changes", Map.of("customer_id", Map.of(
                            "from", CUSTOMER_ID.toString(),
                            "to", UUID.randomUUID().toString())))));

            when(orderEventRepository.findAllByOrganizationIdAndOrderIdOrderByOccurredAtAsc(ORG, ORDER_ID))
                    .thenReturn(List.of(event));

            OrderEventResponse response = service.findEvents(ADMIN, ORDER_ID).get(0);

            assertThat(response.changes()).containsEntry("customer_id", Map.of("changed", true));
            assertThat(response.changes().toString()).doesNotContain(CUSTOMER_ID.toString());
        }

        @Test
        void eventoAntigoComValoresPessoaisNaoDevolveOsValores() {
            Map<String, Object> legacyChanges = new java.util.LinkedHashMap<>();
            legacyChanges.put("recipient_name", fromTo("Maria Antiga", "Maria Nova"));
            legacyChanges.put("recipient_document", fromTo("12345678909", "52998224725"));
            legacyChanges.put("recipient_phone", fromTo("(11) 91111-1111", "(11) 92222-2222"));
            legacyChanges.put("recipient_email", fromTo("antigo@email.com", "novo@email.com"));
            legacyChanges.put("postal_code", fromTo("01001-000", "02002-000"));
            legacyChanges.put("street", fromTo("Rua Antiga", "Rua Nova"));
            legacyChanges.put("address_number", fromTo("10", "20"));
            legacyChanges.put("complement", fromTo("Apto 1", "Apto 2"));
            legacyChanges.put("neighborhood", fromTo("Centro", "Vila Nova"));
            legacyChanges.put("city", fromTo("São Paulo", "Campinas"));
            legacyChanges.put("state", fromTo("SP", "RJ"));
            legacyChanges.put("country_code", fromTo("BR", "PT"));
            legacyChanges.put("recipientEmail", fromTo("camel@email.com", "camel2@email.com"));

            OrderResponseChanges response = eventChanges(legacyChanges);

            for (String field : legacyChanges.keySet()) {
                assertThat(response.changes()).containsEntry(field, Map.of("changed", true));
            }

            assertThat(response.changes().toString()).doesNotContain(
                    "Maria", "12345678909", "52998224725", "91111", "92222", "antigo@email.com",
                    "novo@email.com", "01001", "02002", "Rua", "Apto", "Centro", "Vila Nova",
                    "São Paulo", "Campinas", "SP", "RJ", "PT", "camel");
        }

        @Test
        void eventoAntigoPreservaValoresOperacionais() {
            Map<String, Object> legacyChanges = new java.util.LinkedHashMap<>();
            legacyChanges.put("shipping_cost", fromTo("10.00", "15.00"));
            legacyChanges.put("discount", fromTo("0.00", "5.00"));
            legacyChanges.put("order_number", fromTo("PED-1", "PED-2"));
            legacyChanges.put("notes", fromTo(null, "Portão azul"));
            legacyChanges.put("items", Map.of("added", 1, "updated", 0, "removed", 0));
            legacyChanges.put("street", fromTo("Rua Antiga", "Rua Nova"));

            Map<String, Object> changes = eventChanges(legacyChanges).changes();

            assertThat(changes).containsEntry("shipping_cost", fromTo("10.00", "15.00"));
            assertThat(changes).containsEntry("discount", fromTo("0.00", "5.00"));
            assertThat(changes).containsEntry("order_number", fromTo("PED-1", "PED-2"));
            // Observações são texto livre: o histórico só indica que mudaram.
            assertThat(changes).containsEntry("notes", Map.of("changed", true));
            assertThat(changes).containsEntry("items", Map.of("added", 1, "updated", 0, "removed", 0));
            assertThat(changes).containsEntry("street", Map.of("changed", true));
        }

        @Test
        void observacoesNaoTemOConteudoExibido() {
            Map<String, Object> legacyChanges = new java.util.LinkedHashMap<>();
            legacyChanges.put("notes", fromTo(
                    "Ligar para (11) 98888-7777",
                    "Entregar na Rua das Flores, 321 - CPF 52998224725"));

            Map<String, Object> changes = eventChanges(legacyChanges).changes();

            assertThat(changes).containsEntry("notes", Map.of("changed", true));
            assertThat(changes.toString()).doesNotContain(
                    "Ligar", "98888", "7777", "Rua das Flores", "321", "52998224725");
        }

        @Test
        void historicoContinuaIndicandoQueObservacoesForamAlteradas() {
            Map<String, Object> legacyChanges = new java.util.LinkedHashMap<>();
            legacyChanges.put("notes", fromTo(null, "Portão azul"));

            Map<String, Object> changes = eventChanges(legacyChanges).changes();

            assertThat(changes).containsOnlyKeys("notes");
            assertThat(changes.get("notes")).isEqualTo(Map.of("changed", true));
        }

        @Test
        void camposOperacionaisContinuamExibindoValorAnteriorENovo() {
            Map<String, Object> legacyChanges = new java.util.LinkedHashMap<>();
            legacyChanges.put("order_number", fromTo("PED-1", "PED-2"));
            legacyChanges.put("placed_at", fromTo("2026-12-01T10:00:00Z", "2026-12-02T11:30:00Z"));
            legacyChanges.put("shipping_cost", fromTo("10.00", "15.00"));
            legacyChanges.put("discount", fromTo(null, "5.00"));

            Map<String, Object> changes = eventChanges(legacyChanges).changes();

            assertThat(changes).containsEntry("order_number", fromTo("PED-1", "PED-2"));
            assertThat(changes).containsEntry("placed_at",
                    fromTo("2026-12-01T10:00:00Z", "2026-12-02T11:30:00Z"));
            assertThat(changes).containsEntry("shipping_cost", fromTo("10.00", "15.00"));
            assertThat(changes).containsEntry("discount", fromTo(null, "5.00"));
        }

        @Test
        void campoOperacionalSemFromOuSemToNaoExpoeValorParcial() {
            Map<String, Object> legacyChanges = new java.util.LinkedHashMap<>();
            legacyChanges.put("shipping_cost", Map.of("to", "15.00"));
            legacyChanges.put("discount", Map.of("from", "3.00"));
            legacyChanges.put("order_number", Map.of());

            Map<String, Object> changes = eventChanges(legacyChanges).changes();

            assertThat(changes).containsEntry("shipping_cost", Map.of("changed", true));
            assertThat(changes).containsEntry("discount", Map.of("changed", true));
            assertThat(changes).containsEntry("order_number", Map.of("changed", true));
            assertThat(changes.toString()).doesNotContain("15.00", "3.00", "from=", "to=");
        }

        @Test
        void blocosDeCamposMantemSomenteNomesDeCampos() {
            Map<String, Object> legacyChanges = new java.util.LinkedHashMap<>();
            // Formato atual.
            legacyChanges.put("recipient", Map.of("fields", List.of("name", "address")));
            // Versão anterior: bloco do cliente com nomes de campos e, hipoteticamente, valores.
            legacyChanges.put("customer", Map.of(
                    "fields", List.of("phone", "Maria Vazada"),
                    "from", "(11) 91111-1111",
                    "to", "(11) 92222-2222"));

            Map<String, Object> changes = eventChanges(legacyChanges).changes();

            assertThat(changes).containsEntry("recipient", Map.of("fields", List.of("name", "address")));
            assertThat(changes).containsEntry("customer", Map.of("fields", List.of("phone")));
            assertThat(changes.toString()).doesNotContain("Maria Vazada", "91111", "92222");
        }

        @Test
        void eventoDeCriacaoComClienteNovoContinuaLegivel() {
            Map<String, Object> legacyChanges = new java.util.LinkedHashMap<>();
            legacyChanges.put("customer", Map.of("created", true));

            assertThat(eventChanges(legacyChanges).changes())
                    .containsEntry("customer", Map.of("created", true));
        }

        @Test
        void chaveDesconhecidaComDadosPessoaisEDescartada() {
            Map<String, Object> legacyChanges = new java.util.LinkedHashMap<>();
            legacyChanges.put("recipient_address_details", fromTo("Rua A, 123", "Rua B, 456"));
            legacyChanges.put("shipping_cost", fromTo("10.00", "15.00"));

            Map<String, Object> changes = eventChanges(legacyChanges).changes();

            assertThat(changes).doesNotContainKey("recipient_address_details");
            assertThat(changes).containsEntry("shipping_cost", fromTo("10.00", "15.00"));
            assertThat(changes.toString()).doesNotContain("Rua A", "Rua B", "123", "456");
        }

        @Test
        void chaveDesconhecidaAninhadaEmCampoOperacionalNaoEDevolvida() {
            Map<String, Object> nestedShipping = new java.util.LinkedHashMap<>();
            nestedShipping.put("from", "10.00");
            nestedShipping.put("to", "15.00");
            nestedShipping.put("recipient_address_details", fromTo("Rua A, 123", "Rua B, 456"));

            Map<String, Object> legacyChanges = new java.util.LinkedHashMap<>();
            legacyChanges.put("shipping_cost", nestedShipping);
            // Valor operacional que, por engano, guarda uma estrutura com dados pessoais.
            legacyChanges.put("notes", fromTo(null,
                    Map.of("recipient_address_details", fromTo("Rua A, 123", "Rua B, 456"))));
            legacyChanges.put("items", Map.of(
                    "added", 1, "updated", 0, "removed", 0,
                    "recipient_address_details", fromTo("Rua A, 123", "Rua B, 456")));
            legacyChanges.put("recipient", Map.of(
                    "fields", List.of("address"),
                    "recipient_address_details", fromTo("Rua A, 123", "Rua B, 456")));
            // Bloco desconhecido com estrutura aninhada.
            legacyChanges.put("delivery", Map.of(
                    "recipient_address_details", fromTo("Rua A, 123", "Rua B, 456")));

            Map<String, Object> changes = eventChanges(legacyChanges).changes();

            assertThat(changes).containsEntry("shipping_cost", fromTo("10.00", "15.00"));
            assertThat(changes).containsEntry("notes", Map.of("changed", true));
            assertThat(changes).containsEntry("items", Map.of("added", 1, "updated", 0, "removed", 0));
            assertThat(changes).containsEntry("recipient", Map.of("fields", List.of("address")));
            assertThat(changes).doesNotContainKey("delivery");
            assertThat(changes.toString()).doesNotContain(
                    "recipient_address_details", "Rua A", "Rua B", "123", "456");
        }

        private record OrderResponseChanges(Map<String, Object> changes) {
        }

        private OrderResponseChanges eventChanges(Map<String, Object> legacyChanges) {
            OrderEvent event = new OrderEvent();
            event.setMetadata(new java.util.HashMap<>(Map.of(
                    "user_id", USER.toString(),
                    "changes", legacyChanges)));

            when(orderEventRepository.findAllByOrganizationIdAndOrderIdOrderByOccurredAtAsc(ORG, ORDER_ID))
                    .thenReturn(List.of(event));

            return new OrderResponseChanges(service.findEvents(ADMIN, ORDER_ID).get(0).changes());
        }

        private static Map<String, Object> fromTo(Object from, Object to) {
            Map<String, Object> change = new java.util.LinkedHashMap<>();
            change.put("from", from);
            change.put("to", to);
            return change;
        }

        @Test
        void buscaNomesSomenteNaOrganizacaoDoPedido() {
            when(orderEventRepository.findAllByOrganizationIdAndOrderIdOrderByOccurredAtAsc(ORG, ORDER_ID))
                    .thenReturn(List.of(statusEvent(USER.toString())));

            service.findEvents(ADMIN, ORDER_ID);

            verify(appUserRepository).findAllByOrganizationIdAndIdIn(eq(ORG), any());
            verify(appUserRepository, never()).findAllByOrganizationIdAndIdIn(eq(OTHER_ORG), any());
        }

        private OrderEvent statusEvent(String userId) {
            OrderEvent event = new OrderEvent();
            event.setTitle("Status alterado para Cancelado");
            event.setMetadata(new java.util.HashMap<>(Map.of(
                    "user_id", userId,
                    "from", "pending",
                    "to", "cancelled")));
            return event;
        }
    }

    // ------------------------------------------------------------------
    // Descrição e unidade dos itens (preservadas na edição)
    // ------------------------------------------------------------------

    @Nested
    class DescricaoEUnidadeDosItens {

        @BeforeEach
        void itensComDescricaoEUnidade() {
            itemById(ITEM_A).setDescription("Cadeira giratória preta");
            itemById(ITEM_A).setUnit("UN");
            itemById(ITEM_B).setUnit("CX");
        }

        @Test
        void edicaoSoDeObservacoesNaoAlteraItens() {
            service.update(ADMIN, ORDER_ID, requestFromCurrent().notes("Portão azul").build());

            assertThat(itemById(ITEM_A).getDescription()).isEqualTo("Cadeira giratória preta");
            assertThat(itemById(ITEM_A).getUnit()).isEqualTo("UN");
            assertThat(itemById(ITEM_B).getUnit()).isEqualTo("CX");
            verify(orderItemRepository, never()).saveAll(anyList());
            assertThat(changes(capturedEvent().getMetadata())).containsOnlyKeys("notes");
        }

        @Test
        void alterarQuantidadePreservaDescricaoEUnidade() {
            service.update(ADMIN, ORDER_ID, requestFromCurrent().quantity(ITEM_A, "2").build());

            assertThat(itemById(ITEM_A).getQuantity()).isEqualByComparingTo("2");
            assertThat(itemById(ITEM_A).getDescription()).isEqualTo("Cadeira giratória preta");
            assertThat(itemById(ITEM_A).getUnit()).isEqualTo("UN");
            assertThat(itemById(ITEM_B).getUnit()).isEqualTo("CX");
        }

        @Test
        void emSeparacaoEProntoNaoHaFalsoConflito() {
            for (String status : List.of("picking", "ready")) {
                order.setStatus(status);

                service.update(ADMIN, ORDER_ID, requestFromCurrent()
                        .notes("Observação " + status)
                        .recipientPhone("(11) 9" + status.length() + "000-0000")
                        .build());

                assertThat(order.getNotes()).isEqualTo("Observação " + status);
            }

            verify(orderItemRepository, never()).saveAll(anyList());
        }

        @Test
        void bloqueioDeProdutosContinuaEmSeparacaoEPronto() {
            for (String status : List.of("picking", "ready")) {
                order.setStatus(status);

                assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID,
                        requestFromCurrent().description(ITEM_A, "Outra descrição").build()))
                        .isInstanceOf(BusinessConflictException.class)
                        .hasMessageContaining("produtos e quantidades");

                assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID,
                        requestFromCurrent().quantity(ITEM_A, "9").build()))
                        .isInstanceOf(BusinessConflictException.class)
                        .hasMessageContaining("produtos e quantidades");
            }

            assertThat(itemById(ITEM_A).getDescription()).isEqualTo("Cadeira giratória preta");
            verify(orderRepository, never()).save(any());
        }

        @Test
        void telaAntigaQueApagavaDescricaoContinuaBloqueadaEmSeparacao() {
            // Comportamento anterior da tela (descrição e unidade nulas): conta como troca de produto.
            order.setStatus("picking");

            assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID,
                    requestFromCurrent().withoutDescriptionAndUnit().notes("x").build()))
                    .isInstanceOf(BusinessConflictException.class);
        }
    }

    // ------------------------------------------------------------------
    // Entregas não canceladas: somente observações
    // ------------------------------------------------------------------

    @Nested
    class EdicaoComEntregasNaoCanceladas {

        @Test
        void entregaDisponivelPermiteSomenteObservacoes() {
            assertSomenteObservacoes("available");
        }

        @Test
        void entregaAceitaPermiteSomenteObservacoes() {
            assertSomenteObservacoes("accepted");
        }

        @Test
        void entregaEmRotaPermiteSomenteObservacoes() {
            assertSomenteObservacoes("in_route");
        }

        @Test
        void entregaConcluidaPermiteSomenteObservacoes() {
            assertSomenteObservacoes("delivered");
        }

        @Test
        void entregaComFalhaPermiteSomenteObservacoes() {
            assertSomenteObservacoes("failed");
        }

        @Test
        void entregasSoCanceladasNaoBloqueiam() {
            withDeliveries(List.of("cancelled", "cancelled"), Map.of());

            service.update(ADMIN, ORDER_ID, requestFromCurrent()
                    .recipientName("Maria Souza")
                    .street("Rua Nova")
                    .shippingCost("15.00")
                    .quantity(ITEM_B, "2")
                    .build());

            assertThat(order.getRecipientName()).isEqualTo("Maria Souza");
            assertThat(order.getStreet()).isEqualTo("Rua Nova");
            assertThat(order.getShippingCost()).isEqualByComparingTo("15.00");
            assertThat(itemById(ITEM_B).getQuantity()).isEqualByComparingTo("2");
        }

        @Test
        void umaCanceladaEOutraAtivaBloqueia() {
            withDeliveries(List.of("cancelled", "accepted"), Map.of());

            assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID,
                    requestFromCurrent().recipientPhone("(11) 98888-8888").build()))
                    .isInstanceOf(BusinessConflictException.class)
                    .hasMessage(OrderService.ACTIVE_DELIVERIES_MESSAGE);
        }

        @Test
        void entregaAtivaBloqueiaItensAindaNaoDistribuidos() {
            // Entrega ativa sem nenhum item distribuído: os produtos continuam bloqueados.
            withDeliveries(List.of("available"), Map.of());

            assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID,
                    requestFromCurrent().quantity(ITEM_B, "3").build()))
                    .isInstanceOf(BusinessConflictException.class)
                    .hasMessage(OrderService.ACTIVE_DELIVERIES_MESSAGE);
            assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID,
                    requestFromCurrent().addItem("Banco", "1", "10.00").build()))
                    .isInstanceOf(BusinessConflictException.class);

            assertThat(itemById(ITEM_B).getQuantity()).isEqualByComparingTo("1");
            verify(orderItemRepository, never()).saveAll(anyList());
        }

        @Test
        void trocaDeClienteNaoContornaOBloqueio() {
            UUID outroCliente = UUID.randomUUID();
            Customer outro = customerWithId(outroCliente);
            when(customerRepository.findByOrganizationIdAndId(ORG, outroCliente)).thenReturn(Optional.of(outro));
            withDeliveries(List.of("available"), Map.of());

            assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID,
                    requestFromCurrent().customerId(outroCliente).build()))
                    .isInstanceOf(BusinessConflictException.class)
                    .hasMessage(OrderService.ACTIVE_DELIVERIES_MESSAGE);

            assertThat(order.getCustomerId()).isEqualTo(CUSTOMER_ID);
        }

        @Test
        void observacoesFicamNoHistoricoSemExporOConteudo() {
            withDeliveries(List.of("in_route"), Map.of());

            service.update(ADMIN, ORDER_ID, requestFromCurrent().notes("Ligar para (11) 97777-0000").build());

            OrderEvent event = capturedEvent();
            when(orderEventRepository.findAllByOrganizationIdAndOrderIdOrderByOccurredAtAsc(ORG, ORDER_ID))
                    .thenReturn(List.of(event));

            Map<String, Object> publicChanges = service.findEvents(ADMIN, ORDER_ID).get(0).changes();
            assertThat(publicChanges).containsEntry("notes", Map.of("changed", true));
            assertThat(publicChanges.toString()).doesNotContain("97777");
        }

        @Test
        void naoAlteraStatusDasEntregas() {
            withDeliveries(List.of("accepted"), Map.of());

            assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID,
                    requestFromCurrent().street("Rua Nova").build()))
                    .isInstanceOf(BusinessConflictException.class);

            verify(deliveryQueryService).summarize(ORG, ORDER_ID);
            org.mockito.Mockito.verifyNoMoreInteractions(deliveryQueryService);
        }

        private void assertSomenteObservacoes(String deliveryStatus) {
            withDeliveries(List.of(deliveryStatus), Map.of());

            List<RequestBuilder> tentativas = List.of(
                    requestFromCurrent().recipientName("Outro Nome"),
                    requestFromCurrent().recipientDocument("529.982.247-25"),
                    requestFromCurrent().recipientPhone("(11) 98888-8888"),
                    requestFromCurrent().recipientEmail("novo@email.com"),
                    requestFromCurrent().street("Rua Nova"),
                    requestFromCurrent().shippingCost("30.00"),
                    requestFromCurrent().orderNumber("PED-9"),
                    requestFromCurrent().quantity(ITEM_B, "2"),
                    requestFromCurrent().removeItem(ITEM_B));

            for (RequestBuilder tentativa : tentativas) {
                assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID, tentativa.build()))
                        .isInstanceOf(BusinessConflictException.class)
                        .hasMessage(OrderService.ACTIVE_DELIVERIES_MESSAGE);
            }

            verify(orderRepository, never()).save(any());

            service.update(ADMIN, ORDER_ID, requestFromCurrent().notes("Somente observação").build());

            assertThat(order.getNotes()).isEqualTo("Somente observação");
            assertThat(order.getRecipientName()).isEqualTo("Maria");
            assertThat(order.getStreet()).isEqualTo("Rua Antiga");
        }
    }

    // ------------------------------------------------------------------
    // Regras por status, sem entregas não canceladas
    // ------------------------------------------------------------------

    @Nested
    class RegrasPorStatus {

        @Test
        void recebidoPermiteNomeDocumentoContatoEnderecoProdutosEValores() {
            service.update(ADMIN, ORDER_ID, requestFromCurrent()
                    .recipient("Ana", "529.982.247-25", "(11) 90000-0000", "ana@email.com")
                    .street("Rua Nova")
                    .shippingCost("20.00")
                    .quantity(ITEM_A, "2")
                    .notes("Entregar à tarde")
                    .build());

            assertThat(order.getRecipientName()).isEqualTo("Ana");
            assertThat(order.getRecipientDocument()).isEqualTo("52998224725");
            assertThat(order.getStreet()).isEqualTo("Rua Nova");
            assertThat(order.getShippingCost()).isEqualByComparingTo("20.00");
            assertThat(itemById(ITEM_A).getQuantity()).isEqualByComparingTo("2");
        }

        @Test
        void emSeparacaoEProntoBloqueiamNome() {
            for (String status : List.of("picking", "ready")) {
                order.setStatus(status);

                assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID,
                        requestFromCurrent().recipientName("Outro Nome").build()))
                        .isInstanceOf(BusinessConflictException.class)
                        .hasMessageContaining("nome e o CPF/CNPJ do destinatário");
            }

            assertThat(order.getRecipientName()).isEqualTo("Maria");
            verify(orderRepository, never()).save(any());
        }

        @Test
        void emSeparacaoEProntoBloqueiamDocumento() {
            for (String status : List.of("picking", "ready")) {
                order.setStatus(status);

                assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID,
                        requestFromCurrent().recipientDocument("529.982.247-25").build()))
                        .isInstanceOf(BusinessConflictException.class)
                        .hasMessageContaining("CPF/CNPJ");
            }

            assertThat(order.getRecipientDocument()).isNull();
        }

        @Test
        void emSeparacaoEProntoPermitemTelefoneEmailEnderecoEObservacoes() {
            for (String status : List.of("picking", "ready")) {
                order.setStatus(status);

                service.update(ADMIN, ORDER_ID, requestFromCurrent()
                        .recipientPhone("(11) 9" + status.length() + "111-1111")
                        .recipientEmail(status + "@email.com")
                        .street("Rua " + status)
                        .notes("Obs " + status)
                        .build());

                assertThat(order.getRecipientEmail()).isEqualTo(status + "@email.com");
                assertThat(order.getStreet()).isEqualTo("Rua " + status);
                assertThat(order.getNotes()).isEqualTo("Obs " + status);
            }

            assertThat(order.getRecipientName()).isEqualTo("Maria");
        }

        @Test
        void emSeparacaoEProntoBloqueiamTrocaDoClienteAssociado() {
            UUID outroCliente = UUID.randomUUID();
            when(customerRepository.findByOrganizationIdAndId(ORG, outroCliente))
                    .thenReturn(Optional.of(customerWithId(outroCliente)));

            for (String status : List.of("picking", "ready")) {
                order.setStatus(status);

                assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID,
                        requestFromCurrent().customerId(outroCliente).build()))
                        .isInstanceOf(BusinessConflictException.class)
                        .hasMessageContaining("cliente");
            }

            assertThat(order.getCustomerId()).isEqualTo(CUSTOMER_ID);
        }

        @Test
        void importadoPermiteSomenteObservacoesEmQualquerStatus() {
            order.setSource("bling");
            order.setExternalOrderId("BL-9");

            for (String status : List.of("pending", "picking", "ready")) {
                order.setStatus(status);

                assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID, requestFromCurrent()
                        .source("bling").externalOrderId("BL-9").recipientPhone("(11) 93333-3333").build()))
                        .isInstanceOf(BusinessConflictException.class)
                        .hasMessageContaining("importado");

                service.update(ADMIN, ORDER_ID, requestFromCurrent()
                        .source("bling").externalOrderId("BL-9").notes("Obs " + status).build());

                assertThat(order.getNotes()).isEqualTo("Obs " + status);
            }
        }

        @Test
        void canceladoNaoPermiteNemObservacoes() {
            order.setStatus("cancelled");

            assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID, requestFromCurrent().notes("x").build()))
                    .isInstanceOf(BusinessConflictException.class);
        }
    }

    // ------------------------------------------------------------------
    // Histórico do evento de criação (cliente cadastrado junto com o pedido)
    // ------------------------------------------------------------------

    @Nested
    class HistoricoDaCriacao {

        @Test
        void eventoCompletoInformaClienteCadastradoSemDadosPessoais() {
            CustomerResolution novo = resolution(null, "Pedro Novo", "11144477735", "(11) 95555-5555", "pedro@email.com");
            when(customerService.resolveForOrder(eq(ORG), any())).thenReturn(novo);
            when(customerService.applyForOrder(ORG, novo)).thenReturn(customerWithId(CUSTOMER_ID));

            service.create(ADMIN, requestFromCurrent().withoutCustomerId()
                    .recipient(null, null, null, null)
                    .customer("Pedro Novo", "111.444.777-35", "(11) 95555-5555", "pedro@email.com")
                    .build());

            OrderEvent created = capturedEvent();
            when(orderEventRepository.findAllByOrganizationIdAndOrderIdOrderByOccurredAtAsc(ORG, ORDER_ID))
                    .thenReturn(List.of(created));

            OrderEventResponse response = service.findEvents(ADMIN, ORDER_ID).get(0);

            assertThat(response.eventType()).isEqualTo("order_created");
            assertThat(response.changes()).isEqualTo(Map.of("customer", Map.of("created", true)));
            assertThat(response.toString())
                    .doesNotContain("Pedro", "11144477735", "95555", "pedro@email.com");
        }

        @Test
        void clienteJaCadastradoApareceComoNaoCriado() {
            service.create(ADMIN, requestFromCurrent().build());

            OrderEvent created = capturedEvent();
            when(orderEventRepository.findAllByOrganizationIdAndOrderIdOrderByOccurredAtAsc(ORG, ORDER_ID))
                    .thenReturn(List.of(created));

            assertThat(service.findEvents(ADMIN, ORDER_ID).get(0).changes())
                    .isEqualTo(Map.of("customer", Map.of("created", false)));
        }

        @Test
        void eventoAntigoComClienteForaDeChangesContinuaLegivel() {
            OrderEvent legacy = new OrderEvent();
            legacy.setEventType("order_created");
            legacy.setMetadata(new java.util.HashMap<>(Map.of(
                    "user_id", USER.toString(),
                    "status", "pending",
                    "customer", Map.of("created", true, "name", "Vazado"))));
            when(orderEventRepository.findAllByOrganizationIdAndOrderIdOrderByOccurredAtAsc(ORG, ORDER_ID))
                    .thenReturn(List.of(legacy));

            Map<String, Object> publicChanges = service.findEvents(ADMIN, ORDER_ID).get(0).changes();

            assertThat(publicChanges).isEqualTo(Map.of("customer", Map.of("created", true)));
            assertThat(publicChanges.toString()).doesNotContain("Vazado");
        }
    }

    // ------------------------------------------------------------------
    // Identificador externo duplicado: 409
    // ------------------------------------------------------------------

    @Nested
    class IdentificadorExterno {

        @Test
        void duplicadoNaCriacaoEhConflito() {
            when(orderRepository.findByOrganizationIdAndSourceAndExternalOrderId(ORG, "bling", "BL-1"))
                    .thenReturn(Optional.of(newOrder("pending", "bling")));

            assertThatThrownBy(() -> service.create(ADMIN,
                    requestFromCurrent().source("bling").externalOrderId("BL-1").build()))
                    .isInstanceOf(BusinessConflictException.class)
                    .hasMessage("Já existe um pedido com este identificador externo.");

            verify(orderRepository, never()).save(any());
        }
    }

    // ------------------------------------------------------------------
    // Limites dos campos (colunas de orders e order_items)
    // ------------------------------------------------------------------

    @Nested
    class LimitesDosCampos {

        @Test
        void nomeDoDestinatarioNoLimiteEAcima() {
            service.update(ADMIN, ORDER_ID, requestFromCurrent().recipientName("a".repeat(150)).build());
            assertThat(order.getRecipientName()).hasSize(150);

            assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID,
                    requestFromCurrent().recipientName("a".repeat(151)).build()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Nome do destinatário deve ter no máximo 150 caracteres.");
        }

        @Test
        void estadoNoLimiteEAcima() {
            service.update(ADMIN, ORDER_ID, requestFromCurrent().state("S".repeat(100)).build());
            assertThat(order.getState()).hasSize(100);

            assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID,
                    requestFromCurrent().state("S".repeat(101)).build()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Estado deve ter no máximo 100 caracteres.");
        }

        @Test
        void paisComDuasLetras() {
            service.create(ADMIN, requestFromCurrent().countryCode("pt").build());
            assertThat(savedOrder().getCountryCode()).isEqualTo("PT");

            assertThatThrownBy(() -> service.create(ADMIN, requestFromCurrent().countryCode("BRA").build()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("País deve ser informado com 2 letras (ex.: BR).");
        }

        @Test
        void numeroDoPedidoProdutoESkuAcimaDoLimite() {
            assertThatThrownBy(() -> service.create(ADMIN, requestFromCurrent().orderNumber("P".repeat(101)).build()))
                    .hasMessage("Número do pedido deve ter no máximo 100 caracteres.");
            assertThatThrownBy(() -> service.create(ADMIN, requestFromCurrent().productName(ITEM_A, "C".repeat(201)).build()))
                    .hasMessage("Nome do produto deve ter no máximo 200 caracteres.");
            assertThatThrownBy(() -> service.create(ADMIN, requestFromCurrent().sku(ITEM_A, "S".repeat(101)).build()))
                    .hasMessage("SKU deve ter no máximo 100 caracteres.");

            verify(orderRepository, never()).save(any());
        }

        @Test
        void produtoObrigatorio() {
            assertThatThrownBy(() -> service.create(ADMIN, requestFromCurrent().productName(ITEM_A, "  ").build()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Todos os itens devem ter o nome do produto.");
        }
    }

    // ------------------------------------------------------------------
    // Documento legado do destinatário (sem validação de dígitos na época)
    // ------------------------------------------------------------------

    @Nested
    class DocumentoLegadoDoDestinatario {

        @BeforeEach
        void documentoAntigoInvalido() {
            order.setRecipientDocument("12345678900");
        }

        @Test
        void preservadoAoAtualizarEndereco() {
            service.update(ADMIN, ORDER_ID, requestFromCurrent().street("Rua Nova").build());

            assertThat(order.getStreet()).isEqualTo("Rua Nova");
            assertThat(order.getRecipientDocument()).isEqualTo("12345678900");
            assertThat(changes(capturedEvent().getMetadata()))
                    .containsEntry("recipient", Map.of("fields", List.of("address")));
        }

        @Test
        void preservadoQuandoReenviadoComMascara() {
            service.update(ADMIN, ORDER_ID, requestFromCurrent()
                    .recipientDocument("123.456.789-00").recipientPhone("(11) 92222-2222").build());

            assertThat(order.getRecipientDocument()).isEqualTo("12345678900");
            assertThat(order.getRecipientPhone()).isEqualTo("(11) 92222-2222");
        }

        @Test
        void trocaPorOutroInvalidoEhRecusada() {
            assertThatThrownBy(() -> service.update(ADMIN, ORDER_ID,
                    requestFromCurrent().recipientDocument("111.444.777-00").build()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("CPF inválido");

            assertThat(order.getRecipientDocument()).isEqualTo("12345678900");
        }

        @Test
        void trocaPorValidoEhNormalizada() {
            service.update(ADMIN, ORDER_ID, requestFromCurrent().recipientDocument("111.444.777-35").build());

            assertThat(order.getRecipientDocument()).isEqualTo("11144477735");
        }
    }

    // ------------------------------------------------------------------
    // Auxiliares
    // ------------------------------------------------------------------

    private static Customer customerWithId(UUID id) {
        Customer customer = Customer.newForOrganization(ORG);
        ReflectionTestUtils.setField(customer, "id", id);
        customer.setName("Maria");
        return customer;
    }

    private static CustomerResolution resolution(
            Customer existing, String name, String document, String phone, String email) {
        return new CustomerResolution(existing, name, document, phone, email);
    }

    private Order savedOrder() {
        ArgumentCaptor<Order> captor = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository).save(captor.capture());
        return captor.getValue();
    }

    private void withDeliveries(List<String> statuses, Map<UUID, BigDecimal> allocated) {
        when(deliveryQueryService.summarize(ORG, ORDER_ID))
                .thenReturn(new OrderDeliverySummary(statuses, allocated));
    }

    private OrderEvent capturedEvent() {
        ArgumentCaptor<OrderEvent> captor = ArgumentCaptor.forClass(OrderEvent.class);
        verify(orderEventRepository).save(captor.capture());
        return captor.getValue();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> changes(Map<String, Object> metadata) {
        return (Map<String, Object>) metadata.get("changes");
    }

    private OrderItem itemById(UUID id) {
        return items.stream().filter(item -> item.getId().equals(id)).findFirst().orElseThrow();
    }

    private static OrderStatusUpdateRequest status(String status, String reason) {
        return new OrderStatusUpdateRequest(status, reason);
    }

    private static Order newOrder(String status, String source) {
        Order order = new Order();
        ReflectionTestUtils.setField(order, "id", ORDER_ID);
        order.setOrganizationId(ORG);
        order.setCustomerId(CUSTOMER_ID);
        order.setStatus(status);
        order.setSource(source);
        order.setOrderNumber("PED-1");
        order.setShippingCost(new BigDecimal("0.00"));
        order.setDiscount(new BigDecimal("0.00"));
        order.setSubtotal(new BigDecimal("1000.00"));
        order.setTotal(new BigDecimal("1000.00"));
        order.setRecipientName("Maria");
        order.setRecipientPhone("(11) 91111-1111");
        order.setStreet("Rua Antiga");
        order.setAddressNumber("10");
        order.setCity("São Paulo");
        order.setState("SP");
        order.setCountryCode("BR");
        return order;
    }

    private static OrderItem newItem(UUID id, String name, String quantity, String price, int position) {
        OrderItem item = new OrderItem();
        ReflectionTestUtils.setField(item, "id", id);
        item.setOrganizationId(ORG);
        item.setOrderId(ORDER_ID);
        item.setProductName(name);
        item.setQuantity(new BigDecimal(quantity));
        item.setUnitPrice(new BigDecimal(price));
        item.setDiscount(new BigDecimal("0.00"));
        item.setTotal(new BigDecimal(price).multiply(new BigDecimal(quantity)));
        item.setPosition(position);
        return item;
    }

    private RequestBuilder requestFromCurrent() {
        return new RequestBuilder(order, items);
    }

    /** Monta uma requisição igual ao estado atual do pedido; cada método altera um ponto. */
    private static final class RequestBuilder {

        private final Order order;
        private final List<ItemData> items = new ArrayList<>();
        private UUID customerId;
        private String source;
        private String externalOrderId;
        private String street;
        private String recipientName;
        private String recipientDocument;
        private String recipientPhone;
        private String recipientEmail;
        private String notes;
        private BigDecimal shippingCost;
        private CustomerData customer;
        private BigDecimal discount;
        private String orderNumber;
        private String state;
        private String countryCode;

        private RequestBuilder(Order order, List<OrderItem> currentItems) {
            this.order = order;
            this.source = null;
            this.customerId = order.getCustomerId();
            this.externalOrderId = order.getExternalOrderId();
            this.street = order.getStreet();
            this.recipientName = order.getRecipientName();
            this.recipientDocument = order.getRecipientDocument();
            this.recipientPhone = order.getRecipientPhone();
            this.recipientEmail = order.getRecipientEmail();
            this.notes = order.getNotes();
            this.shippingCost = order.getShippingCost();
            this.discount = order.getDiscount();
            this.orderNumber = order.getOrderNumber();
            this.state = order.getState();
            this.countryCode = order.getCountryCode();

            // Como a tela de pedidos: descrição e unidade são reenviadas como vieram da API.
            for (OrderItem item : currentItems) {
                items.add(new ItemData(item.getId(), item.getSku(), item.getProductName(),
                        item.getDescription(), item.getUnit(),
                        item.getQuantity(), item.getUnitPrice(), item.getDiscount()));
            }
        }

        RequestBuilder quantity(UUID itemId, String quantity) {
            find(itemId).quantity = new BigDecimal(quantity);
            return this;
        }

        RequestBuilder productName(UUID itemId, String name) {
            find(itemId).productName = name;
            return this;
        }

        RequestBuilder replaceItemId(UUID itemId, UUID newId) {
            find(itemId).id = newId;
            return this;
        }

        RequestBuilder removeItem(UUID itemId) {
            items.remove(find(itemId));
            return this;
        }

        RequestBuilder addItem(String name, String quantity, String price) {
            items.add(new ItemData(null, null, name, null, null, new BigDecimal(quantity),
                    new BigDecimal(price), BigDecimal.ZERO));
            return this;
        }

        RequestBuilder description(UUID itemId, String description) {
            find(itemId).description = description;
            return this;
        }

        /** Simula a tela antiga, que enviava descrição e unidade sempre vazias. */
        RequestBuilder withoutDescriptionAndUnit() {
            items.forEach(item -> {
                item.description = null;
                item.unit = null;
            });
            return this;
        }

        RequestBuilder sku(UUID itemId, String sku) {
            find(itemId).sku = sku;
            return this;
        }

        RequestBuilder customerId(UUID customerId) {
            this.customerId = customerId;
            return this;
        }

        RequestBuilder recipientName(String name) {
            this.recipientName = name;
            return this;
        }

        RequestBuilder recipientEmail(String email) {
            this.recipientEmail = email;
            return this;
        }

        RequestBuilder orderNumber(String orderNumber) {
            this.orderNumber = orderNumber;
            return this;
        }

        RequestBuilder state(String state) {
            this.state = state;
            return this;
        }

        RequestBuilder countryCode(String countryCode) {
            this.countryCode = countryCode;
            return this;
        }

        RequestBuilder source(String source) {
            this.source = source;
            return this;
        }

        RequestBuilder withoutCustomerId() {
            this.customerId = null;
            return this;
        }

        RequestBuilder externalOrderId(String externalOrderId) {
            this.externalOrderId = externalOrderId;
            return this;
        }

        RequestBuilder recipient(String name, String document, String phone, String email) {
            this.recipientName = name;
            this.recipientDocument = document;
            this.recipientPhone = phone;
            this.recipientEmail = email;
            return this;
        }

        RequestBuilder recipientDocument(String document) {
            this.recipientDocument = document;
            return this;
        }

        RequestBuilder street(String street) {
            this.street = street;
            return this;
        }

        RequestBuilder recipientPhone(String phone) {
            this.recipientPhone = phone;
            return this;
        }

        RequestBuilder notes(String notes) {
            this.notes = notes;
            return this;
        }

        RequestBuilder customer(String name, String document, String phone, String email) {
            this.customer = new CustomerData(name, document, phone, email);
            return this;
        }

        RequestBuilder discount(String value) {
            this.discount = new BigDecimal(value);
            return this;
        }

        RequestBuilder shippingCost(String value) {
            this.shippingCost = new BigDecimal(value);
            return this;
        }

        OrderRequest build() {
            List<OrderItemRequest> itemRequests = new ArrayList<>();
            int position = 1;

            for (ItemData item : items) {
                itemRequests.add(new OrderItemRequest(item.id, item.sku, item.productName, item.description,
                        item.quantity, item.unit, item.unitPrice, item.discount, position++));
            }

            return new OrderRequest(
                    customerId, null,
                    source, externalOrderId, orderNumber,
                    shippingCost, discount,
                    null,
                    recipientName, recipientPhone, recipientEmail, recipientDocument,
                    order.getPostalCode(), street, order.getAddressNumber(), order.getComplement(),
                    order.getNeighborhood(), order.getCity(), state, countryCode,
                    notes,
                    itemRequests,
                    customer);
        }

        private ItemData find(UUID itemId) {
            return items.stream().filter(item -> itemId.equals(item.id)).findFirst().orElseThrow();
        }
    }

    private static final class ItemData {
        private UUID id;
        private String sku;
        private String productName;
        private String description;
        private String unit;
        private BigDecimal quantity;
        private final BigDecimal unitPrice;
        private final BigDecimal discount;

        private ItemData(UUID id, String sku, String productName, String description, String unit,
                         BigDecimal quantity, BigDecimal unitPrice, BigDecimal discount) {
            this.id = id;
            this.sku = sku;
            this.productName = productName;
            this.description = description;
            this.unit = unit;
            this.quantity = quantity;
            this.unitPrice = unitPrice;
            this.discount = discount;
        }
    }
}
