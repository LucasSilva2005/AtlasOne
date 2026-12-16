package com.atlasone.api.customer.controller;

import com.atlasone.api.common.exception.GlobalExceptionHandler;
import com.atlasone.api.customer.entity.Customer;
import com.atlasone.api.customer.repository.CustomerRepository;
import com.atlasone.api.customer.service.CustomerService;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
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
 * Endpoints de clientes por HTTP (sem banco): controller, CustomerService, tratamento de
 * erros e serialização. Busca por documento (POST /by-document, documento no corpo),
 * cadastro e edição por DTO, com isolamento entre organizações.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CustomerControllerHttpTest {

    private static final UUID ORG = UUID.randomUUID();
    private static final UUID OTHER_ORG = UUID.randomUUID();
    private static final UUID USER = UUID.randomUUID();
    private static final UUID CUSTOMER_ID = UUID.randomUUID();

    @Mock private CustomerRepository customerRepository;

    private MockMvc mockMvc;
    private Customer existing;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new CustomerController(new CustomerService(customerRepository)))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();

        existing = Customer.newForOrganization(ORG);
        ReflectionTestUtils.setField(existing, "id", CUSTOMER_ID);
        existing.setName("Empresa Alfa");
        existing.setDocument("12ABC34501DE35");
        existing.setPhone("(11) 93333-3333");
        existing.setEmail("contato@alfa.com");
        existing.setNotes("Observação interna do cadastro");

        when(customerRepository.findByOrganizationIdAndDocument(ORG, "12ABC34501DE35"))
                .thenReturn(Optional.of(existing));
        when(customerRepository.findByOrganizationIdAndDocument(eq(OTHER_ORG), any()))
                .thenReturn(Optional.empty());
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void administradorEncontraClientePorDocumentoComMascara() throws Exception {
        authenticateAs("admin", ORG);

        mockMvc.perform(lookup("12.abc.345/01de-35"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(CUSTOMER_ID.toString()))
                .andExpect(jsonPath("$.name").value("Empresa Alfa"))
                .andExpect(jsonPath("$.document").value("12ABC34501DE35"))
                .andExpect(jsonPath("$.phone").value("(11) 93333-3333"))
                .andExpect(jsonPath("$.email").value("contato@alfa.com"))
                // Somente os campos do formulário: nada de observações, status ou organização.
                .andExpect(jsonPath("$.notes").doesNotExist())
                .andExpect(jsonPath("$.status").doesNotExist())
                .andExpect(jsonPath("$.organizationId").doesNotExist());

        verify(customerRepository, never()).save(any());
        verify(customerRepository, never()).saveAndFlush(any());
    }

    @Test
    void operadorTambemBusca() throws Exception {
        authenticateAs("operator", ORG);

        mockMvc.perform(lookup("12ABC34501DE35"))
                .andExpect(status().isOk());
    }

    @Test
    void motoristaRecebe403() throws Exception {
        authenticateAs("driver", ORG);

        mockMvc.perform(lookup("12ABC34501DE35"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(customerRepository);
    }

    @Test
    void documentoInvalidoRetorna400() throws Exception {
        authenticateAs("admin", ORG);

        mockMvc.perform(lookup("12.ABC.345/01DE-99"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("CNPJ inválido."));

        verifyNoInteractions(customerRepository);
    }

    @Test
    void clienteDeOutraOrganizacaoRetorna404SemRevelarDados() throws Exception {
        authenticateAs("admin", OTHER_ORG);

        mockMvc.perform(lookup("12ABC34501DE35"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Nenhum cliente cadastrado com este documento."))
                .andExpect(jsonPath("$.name").doesNotExist());

        verify(customerRepository, never()).findByOrganizationIdAndDocument(eq(ORG), any());
    }

    // ------------------------------------------------------------------
    // Busca por documento: documento no corpo, nunca na URL
    // ------------------------------------------------------------------

    @Test
    void documentoNaoVaiNaUrl() throws Exception {
        authenticateAs("admin", ORG);

        MvcResult result = mockMvc.perform(lookup("12ABC34501DE35"))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getRequest().getRequestURI()).isEqualTo("/api/v1/customers/by-document");
        assertThat(result.getRequest().getQueryString()).isNull();
    }

    @Test
    void buscaAntigaPorGetNaoExisteMais() throws Exception {
        authenticateAs("admin", ORG);

        // Sem rota GET própria, o caminho cai em GET /{id}, que recusa o id inválido (400).
        mockMvc.perform(get("/api/v1/customers/by-document").param("document", "12ABC34501DE35"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.name").doesNotExist());

        verifyNoInteractions(customerRepository);
    }

    @Test
    void corpoSemDocumentoRetorna400() throws Exception {
        authenticateAs("admin", ORG);

        mockMvc.perform(post("/api/v1/customers/by-document")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Informe o CPF ou CNPJ."));

        verifyNoInteractions(customerRepository);
    }

    // ------------------------------------------------------------------
    // Cadastro e edição por DTO
    // ------------------------------------------------------------------

    @Test
    void cadastroSemIdGeraClienteNaOrganizacaoDoToken() throws Exception {
        authenticateAs("admin", ORG);
        when(customerRepository.saveAndFlush(any(Customer.class))).thenAnswer(invocation -> invocation.getArgument(0));

        mockMvc.perform(post("/api/v1/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Nova Empresa", "document": "11.222.333/0001-81",
                                 "phone": "(11) 94444-4444", "email": "nova@empresa.com"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Nova Empresa"))
                .andExpect(jsonPath("$.document").value("11222333000181"));

        ArgumentCaptor<Customer> saved = ArgumentCaptor.forClass(Customer.class);
        verify(customerRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getId()).isNull();
        assertThat(saved.getValue().getOrganizationId()).isEqualTo(ORG);
        assertThat(saved.getValue().getStatus()).isEqualTo("active");
    }

    @Test
    void cadastroIgnoraIdOrganizacaoStatusEDatasDoCorpo() throws Exception {
        authenticateAs("admin", OTHER_ORG);
        when(customerRepository.saveAndFlush(any(Customer.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // Tentativa de sobrescrever o cliente de outra organização enviando o id dele.
        mockMvc.perform(post("/api/v1/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"id": "%s", "organizationId": "%s", "status": "inactive",
                                 "createdAt": "2020-01-01T00:00:00Z", "updatedAt": "2020-01-01T00:00:00Z",
                                 "name": "Invasor"}
                                """.formatted(CUSTOMER_ID, ORG)))
                .andExpect(status().isCreated());

        ArgumentCaptor<Customer> saved = ArgumentCaptor.forClass(Customer.class);
        verify(customerRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getId()).isNull();
        assertThat(saved.getValue().getOrganizationId()).isEqualTo(OTHER_ORG);
        assertThat(saved.getValue().getStatus()).isEqualTo("active");
        assertThat(saved.getValue().getCreatedAt()).isNull();
        assertThat(saved.getValue()).isNotSameAs(existing);
        assertThat(existing.getName()).isEqualTo("Empresa Alfa");
        verify(customerRepository, never()).findByOrganizationIdAndId(any(), eq(CUSTOMER_ID));
    }

    @Test
    void edicaoDeClienteDeOutraOrganizacaoRetorna404SemGravar() throws Exception {
        authenticateAs("admin", OTHER_ORG);
        when(customerRepository.findByOrganizationIdAndId(OTHER_ORG, CUSTOMER_ID)).thenReturn(Optional.empty());

        mockMvc.perform(put("/api/v1/customers/" + CUSTOMER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Invasor\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Cliente não encontrado."));

        verify(customerRepository, never()).saveAndFlush(any());
        assertThat(existing.getName()).isEqualTo("Empresa Alfa");
    }

    @Test
    void edicaoNaoAlteraOrganizacaoStatusNemDatasPeloCorpo() throws Exception {
        authenticateAs("admin", ORG);
        Instant createdAt = Instant.parse("2026-01-10T12:00:00Z");
        ReflectionTestUtils.setField(existing, "createdAt", createdAt);
        when(customerRepository.findByOrganizationIdAndId(ORG, CUSTOMER_ID)).thenReturn(Optional.of(existing));
        when(customerRepository.saveAndFlush(any(Customer.class))).thenAnswer(invocation -> invocation.getArgument(0));

        mockMvc.perform(put("/api/v1/customers/" + CUSTOMER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"id": "%s", "organizationId": "%s", "status": "inactive",
                                 "createdAt": "2020-01-01T00:00:00Z",
                                 "name": "Empresa Alfa Ltda", "document": "12ABC34501DE35",
                                 "phone": "(11) 93333-3333", "email": "contato@alfa.com"}
                                """.formatted(UUID.randomUUID(), OTHER_ORG)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(CUSTOMER_ID.toString()))
                .andExpect(jsonPath("$.name").value("Empresa Alfa Ltda"));

        assertThat(existing.getOrganizationId()).isEqualTo(ORG);
        assertThat(existing.getStatus()).isEqualTo("active");
        assertThat(existing.getCreatedAt()).isEqualTo(createdAt);
        verify(customerRepository).saveAndFlush(existing);
    }

    @Test
    void edicaoNormalDaPropriaOrganizacao() throws Exception {
        authenticateAs("operator", ORG);
        when(customerRepository.findByOrganizationIdAndId(ORG, CUSTOMER_ID)).thenReturn(Optional.of(existing));
        when(customerRepository.saveAndFlush(any(Customer.class))).thenAnswer(invocation -> invocation.getArgument(0));

        mockMvc.perform(put("/api/v1/customers/" + CUSTOMER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Empresa Alfa", "document": "12.ABC.345/01DE-35",
                                 "phone": "(11) 92222-2222", "email": "novo@alfa.com"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value("(11) 92222-2222"))
                .andExpect(jsonPath("$.email").value("novo@alfa.com"))
                .andExpect(jsonPath("$.document").value("12ABC34501DE35"));
    }

    @Test
    void cadastroSemNomeRetorna400() throws Exception {
        authenticateAs("admin", ORG);

        mockMvc.perform(post("/api/v1/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"document\": \"529.982.247-25\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Informe o nome do cliente."));

        verify(customerRepository, never()).saveAndFlush(any());
    }

    @Test
    void motoristaNaoCadastraNemEditaCliente() throws Exception {
        authenticateAs("driver", ORG);

        mockMvc.perform(post("/api/v1/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"X\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/v1/customers/" + CUSTOMER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"X\"}"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(customerRepository);
    }

    private static MockHttpServletRequestBuilder lookup(String document) {
        return post("/api/v1/customers/by-document")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"document\": \"" + document + "\"}");
    }

    private static void authenticateAs(String role, UUID organizationId) {
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .subject(USER.toString())
                .claim("organization_id", organizationId.toString())
                .claim("role", role)
                .build();

        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(
                jwt,
                List.of(new SimpleGrantedAuthority("ROLE_" + role.toUpperCase(Locale.ROOT))),
                jwt.getSubject()));
    }
}
