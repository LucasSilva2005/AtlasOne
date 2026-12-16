package com.atlasone.api.customer.service;

import com.atlasone.api.common.exception.DuplicateDocumentException;
import com.atlasone.api.common.exception.ResourceNotFoundException;
import com.atlasone.api.common.security.AuthenticatedUser;
import com.atlasone.api.customer.dto.CustomerData;
import com.atlasone.api.customer.dto.CustomerRequest;
import com.atlasone.api.customer.entity.Customer;
import com.atlasone.api.customer.repository.CustomerRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CustomerServiceTest {

    private static final UUID ORG = UUID.randomUUID();
    private static final UUID OTHER_ORG = UUID.randomUUID();
    private static final UUID USER = UUID.randomUUID();
    private static final UUID CUSTOMER_ID = UUID.randomUUID();

    private static final AuthenticatedUser ADMIN = new AuthenticatedUser(USER, ORG, "admin");
    private static final AuthenticatedUser OPERATOR = new AuthenticatedUser(USER, ORG, "operator");
    private static final AuthenticatedUser DRIVER = new AuthenticatedUser(USER, ORG, "driver");

    @Mock
    private CustomerRepository customerRepository;

    private CustomerService service;
    private Customer customer;

    @BeforeEach
    void setUp() {
        service = new CustomerService(customerRepository);

        customer = existingCustomer(CUSTOMER_ID, "Maria", "12345678909", "(11) 91111-1111", "maria@email.com");

        when(customerRepository.findByOrganizationIdAndId(ORG, CUSTOMER_ID)).thenReturn(Optional.of(customer));
        when(customerRepository.findAllByOrganizationIdOrderByNameAsc(ORG)).thenReturn(List.of(customer));
        when(customerRepository.saveAndFlush(any(Customer.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    // ------------------------------------------------------------------
    // Permissões
    // ------------------------------------------------------------------

    @Nested
    class Permissoes {

        @Test
        void motoristaNaoListaClientes() {
            assertThatThrownBy(() -> service.findAll(DRIVER)).isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(customerRepository);
        }

        @Test
        void motoristaNaoConsultaCliente() {
            assertThatThrownBy(() -> service.findById(DRIVER, CUSTOMER_ID))
                    .isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(customerRepository);
        }

        @Test
        void motoristaNaoCriaCliente() {
            assertThatThrownBy(() -> service.create(DRIVER, request("João", null)))
                    .isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(customerRepository);
        }

        @Test
        void motoristaNaoEditaCliente() {
            assertThatThrownBy(() -> service.update(DRIVER, CUSTOMER_ID, request("João", null)))
                    .isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(customerRepository);
            assertThat(customer.getName()).isEqualTo("Maria");
        }

        @Test
        void perfilDesconhecidoNaoAcessaClientes() {
            AuthenticatedUser semPerfil = new AuthenticatedUser(USER, ORG, null);

            assertThatThrownBy(() -> service.findAll(semPerfil)).isInstanceOf(AccessDeniedException.class);
        }

        @Test
        void administradorConsultaECriaClientes() {
            assertThat(service.findAll(ADMIN)).containsExactly(customer);

            Customer novo = service.create(ADMIN, request("João", null));

            verify(customerRepository).saveAndFlush(novo);
            assertThat(novo.getOrganizationId()).isEqualTo(ORG);
        }

        @Test
        void operadorConsultaEEditaClientes() {
            assertThat(service.findById(OPERATOR, CUSTOMER_ID)).isSameAs(customer);

            service.update(OPERATOR, CUSTOMER_ID, request("Maria Souza", "123.456.789-09"));

            assertThat(customer.getName()).isEqualTo("Maria Souza");
        }
    }

    // ------------------------------------------------------------------
    // Isolamento entre organizações
    // ------------------------------------------------------------------

    @Nested
    class IsolamentoEntreOrganizacoes {

        private final AuthenticatedUser outraEmpresa = new AuthenticatedUser(USER, OTHER_ORG, "admin");

        @Test
        void naoConsultaClienteDeOutraOrganizacao() {
            when(customerRepository.findByOrganizationIdAndId(OTHER_ORG, CUSTOMER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.findById(outraEmpresa, CUSTOMER_ID))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("não encontrado");

            verify(customerRepository, never()).findByOrganizationIdAndId(eq(ORG), any());
        }

        @Test
        void naoEditaClienteDeOutraOrganizacao() {
            when(customerRepository.findByOrganizationIdAndId(OTHER_ORG, CUSTOMER_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.update(outraEmpresa, CUSTOMER_ID, request("Invasor", null)))
                    .isInstanceOf(ResourceNotFoundException.class);

            verify(customerRepository, never()).saveAndFlush(any());
            assertThat(customer.getName()).isEqualTo("Maria");
        }

        @Test
        void listaSomenteClientesDaPropriaOrganizacao() {
            service.findAll(outraEmpresa);

            verify(customerRepository).findAllByOrganizationIdOrderByNameAsc(OTHER_ORG);
            verify(customerRepository, never()).findAllByOrganizationIdOrderByNameAsc(ORG);
        }

        @Test
        void clienteCriadoRecebeAOrganizacaoDoUsuarioENaoADoCorpoDaRequisicao() {
            Customer novo = service.create(outraEmpresa, request("João", null));

            assertThat(novo.getOrganizationId()).isEqualTo(OTHER_ORG);
            assertThat(novo.getId()).isNull();
            assertThat(novo.getStatus()).isEqualTo("active");
        }

        @Test
        void clienteDoPedidoEhProcuradoSomenteNaOrganizacaoDoPedido() {
            when(customerRepository.findByOrganizationIdAndDocument(OTHER_ORG, "12345678909"))
                    .thenReturn(Optional.empty());

            CustomerResolution resolution = service.resolveForOrder(
                    OTHER_ORG, new CustomerData("Maria", "123.456.789-09", null, null));

            assertThat(resolution.isNew()).isTrue();
            verify(customerRepository, never()).findByOrganizationIdAndDocument(eq(ORG), any());
        }
    }

    // ------------------------------------------------------------------
    // Cliente informado no pedido
    // ------------------------------------------------------------------

    @Nested
    class ClienteDoPedido {

        @Test
        void documentoExistenteAssociaClienteSemAlterarOCadastro() {
            when(customerRepository.findByOrganizationIdAndDocument(ORG, "12345678909"))
                    .thenReturn(Optional.of(customer));

            // Dados diferentes do cadastro: não podem alterar o cliente.
            CustomerResolution resolution = service.resolveForOrder(
                    ORG, new CustomerData("Maria Recebedora", "123.456.789-09", "(11) 98888-8888", "outro@email.com"));

            assertThat(resolution.existing()).isSameAs(customer);
            assertThat(resolution.isNew()).isFalse();

            Customer applied = service.applyForOrder(ORG, resolution);

            assertThat(applied).isSameAs(customer);
            verify(customerRepository, never()).saveAndFlush(any());
            assertThat(customer.getName()).isEqualTo("Maria");
            assertThat(customer.getPhone()).isEqualTo("(11) 91111-1111");
            assertThat(customer.getEmail()).isEqualTo("maria@email.com");
        }

        @Test
        void documentoNovoIndicaCadastroNovoSemGravarNaAnalise() {
            when(customerRepository.findByOrganizationIdAndDocument(ORG, "52998224725"))
                    .thenReturn(Optional.empty());

            CustomerResolution resolution = service.resolveForOrder(
                    ORG, new CustomerData(" João ", "529.982.247-25", " ", "joao@email.com"));

            assertThat(resolution.isNew()).isTrue();
            assertThat(resolution.name()).isEqualTo("João");
            assertThat(resolution.document()).isEqualTo("52998224725");
            assertThat(resolution.phone()).isNull();
            verify(customerRepository, never()).saveAndFlush(any());
        }

        @Test
        void semDocumentoSempreCadastraClienteNovo() {
            CustomerResolution resolution = service.resolveForOrder(
                    ORG, new CustomerData("Consumidor", null, null, null));

            assertThat(resolution.isNew()).isTrue();
            verify(customerRepository, never()).findByOrganizationIdAndDocument(any(), any());
        }

        @Test
        void aplicacaoCriaClienteNovoNaOrganizacao() {
            CustomerResolution resolution = new CustomerResolution(
                    null, "Pedro", "11144477735", null, "pedro@email.com");

            Customer saved = service.applyForOrder(ORG, resolution);

            assertThat(saved.getOrganizationId()).isEqualTo(ORG);
            assertThat(saved.getName()).isEqualTo("Pedro");
            assertThat(saved.getDocument()).isEqualTo("11144477735");
            assertThat(saved.getStatus()).isEqualTo("active");
            verify(customerRepository).saveAndFlush(saved);
        }

        @Test
        void nomeObrigatorio() {
            assertThatThrownBy(() -> service.resolveForOrder(ORG, new CustomerData("  ", null, null, null)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("nome");
        }
    }

    // ------------------------------------------------------------------
    // Busca por documento (formulário de pedido)
    // ------------------------------------------------------------------

    @Nested
    class BuscaPorDocumento {

        @Test
        void retornaSomenteOsCamposDoFormulario() {
            when(customerRepository.findByOrganizationIdAndDocument(ORG, "12345678909"))
                    .thenReturn(Optional.of(customer));

            var found = service.findByDocument(OPERATOR, "123.456.789-09");

            assertThat(found.id()).isEqualTo(CUSTOMER_ID);
            assertThat(found.name()).isEqualTo("Maria");
            assertThat(found.document()).isEqualTo("12345678909");
            assertThat(found.phone()).isEqualTo("(11) 91111-1111");
            assertThat(found.email()).isEqualTo("maria@email.com");
            verify(customerRepository, never()).saveAndFlush(any());
        }

        @Test
        void aceitaCnpjAlfanumericoComMascaraEMinusculas() {
            Customer empresa = existingCustomer(UUID.randomUUID(), "Empresa", "12ABC34501DE35", null, null);
            when(customerRepository.findByOrganizationIdAndDocument(ORG, "12ABC34501DE35"))
                    .thenReturn(Optional.of(empresa));

            assertThat(service.findByDocument(ADMIN, "12.abc.345/01de-35").document())
                    .isEqualTo("12ABC34501DE35");
        }

        @Test
        void motoristaNaoBusca() {
            assertThatThrownBy(() -> service.findByDocument(DRIVER, "123.456.789-09"))
                    .isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(customerRepository);
        }

        @Test
        void documentoInvalidoOuVazioEhRecusado() {
            assertThatThrownBy(() -> service.findByDocument(ADMIN, "123.456.789-00"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("CPF inválido");
            assertThatThrownBy(() -> service.findByDocument(ADMIN, "  "))
                    .isInstanceOf(IllegalArgumentException.class);
            verifyNoInteractions(customerRepository);
        }

        @Test
        void clienteDeOutraOrganizacaoNaoEhRevelado() {
            AuthenticatedUser outraEmpresa = new AuthenticatedUser(USER, OTHER_ORG, "admin");
            when(customerRepository.findByOrganizationIdAndDocument(ORG, "12345678909"))
                    .thenReturn(Optional.of(customer));
            when(customerRepository.findByOrganizationIdAndDocument(OTHER_ORG, "12345678909"))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.findByDocument(outraEmpresa, "123.456.789-09"))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessage("Nenhum cliente cadastrado com este documento.");

            verify(customerRepository, never()).findByOrganizationIdAndDocument(eq(ORG), any());
        }
    }

    // ------------------------------------------------------------------
    // Documentos (CPF, CNPJ numérico e CNPJ alfanumérico)
    // ------------------------------------------------------------------

    @Nested
    class Documentos {

        @Test
        void mantemLetrasDoCnpjAlfanumerico() {
            when(customerRepository.findByOrganizationIdAndDocument(ORG, "12ABC34501DE35"))
                    .thenReturn(Optional.empty());

            CustomerResolution resolution = service.resolveForOrder(
                    ORG, new CustomerData("Empresa", "12.abc.345/01de-35", null, null));

            assertThat(resolution.document()).isEqualTo("12ABC34501DE35");
            verify(customerRepository).findByOrganizationIdAndDocument(ORG, "12ABC34501DE35");
        }

        @Test
        void cnpjNumericoContinuaEncontrandoCadastrosAntigos() {
            Customer antigo = existingCustomer(UUID.randomUUID(), "Empresa", "11222333000181", null, null);
            when(customerRepository.findByOrganizationIdAndDocument(ORG, "11222333000181"))
                    .thenReturn(Optional.of(antigo));

            CustomerResolution resolution = service.resolveForOrder(
                    ORG, new CustomerData("Empresa", "11.222.333/0001-81", null, null));

            assertThat(resolution.existing()).isSameAs(antigo);
        }

        @Test
        void recusaDocumentoInvalidoSemGravar() {
            assertThatThrownBy(() -> service.resolveForOrder(
                    ORG, new CustomerData("Maria", "123.456.789-00", null, null)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("CPF inválido");

            assertThatThrownBy(() -> service.create(ADMIN, request("Empresa", "12.ABC.345/01DE-99")))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("CNPJ inválido");

            verify(customerRepository, never()).saveAndFlush(any());
        }

        @Test
        void naoRemoveCaracteresDesconhecidos() {
            assertThatThrownBy(() -> service.create(ADMIN, request("Maria", "529#982#247#25")))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    // ------------------------------------------------------------------
    // Documento duplicado
    // ------------------------------------------------------------------

    @Nested
    class DocumentoDuplicado {

        @Test
        void documentoJaCadastradoRetornaConflito() {
            when(customerRepository.findByOrganizationIdAndDocument(ORG, "52998224725"))
                    .thenReturn(Optional.of(customer));

            assertThatThrownBy(() -> service.create(ADMIN, request("João", "529.982.247-25")))
                    .isInstanceOf(DuplicateDocumentException.class);

            verify(customerRepository, never()).saveAndFlush(any());
        }

        @Test
        void gravacaoSimultaneaComMesmoDocumentoRetornaConflitoEspecifico() {
            // Outra transação gravou o mesmo documento entre a verificação e a gravação.
            when(customerRepository.findByOrganizationIdAndDocument(ORG, "52998224725"))
                    .thenReturn(Optional.empty());
            when(customerRepository.saveAndFlush(any(Customer.class)))
                    .thenThrow(duplicateDocumentViolation());

            assertThatThrownBy(() -> service.create(ADMIN, request("João", "529.982.247-25")))
                    .isInstanceOf(DuplicateDocumentException.class)
                    .hasMessageContaining("Já existe um cliente com este documento");
        }

        @Test
        void gravacaoSimultaneaDentroDoPedidoTambemRetornaConflito() {
            when(customerRepository.saveAndFlush(any(Customer.class)))
                    .thenThrow(duplicateDocumentViolation());

            CustomerResolution novo = new CustomerResolution(
                    null, "João", "52998224725", null, null);

            assertThatThrownBy(() -> service.applyForOrder(ORG, novo))
                    .isInstanceOf(DuplicateDocumentException.class);
        }

        @Test
        void outraViolacaoDeIntegridadeNaoEhConfundidaComDocumentoDuplicado() {
            when(customerRepository.saveAndFlush(any(Customer.class)))
                    .thenThrow(new DataIntegrityViolationException("x",
                            new ConstraintViolationException("x", new SQLException(), "fk_customers_organization")));

            assertThatThrownBy(() -> service.create(ADMIN, request("João", null)))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .isNotInstanceOf(DuplicateDocumentException.class);
        }
    }

    // ------------------------------------------------------------------
    // Documento legado (gravado antes da validação de dígitos verificadores)
    // ------------------------------------------------------------------

    @Nested
    class DocumentoLegado {

        /** CPF com dígito verificador inválido, gravado por versão anterior (só dígitos). */
        private static final String LEGACY_DOCUMENT = "12345678900";

        private Customer legado;

        @BeforeEach
        void setUpLegacy() {
            legado = existingCustomer(CUSTOMER_ID, "Cliente Antigo", LEGACY_DOCUMENT, "(11) 90000-0000", "antigo@email.com");
            when(customerRepository.findByOrganizationIdAndId(ORG, CUSTOMER_ID)).thenReturn(Optional.of(legado));
        }

        @Test
        void legadoInvalidoEhPreservadoAoAtualizarTelefone() {
            service.update(ADMIN, CUSTOMER_ID,
                    new CustomerRequest("Cliente Antigo", LEGACY_DOCUMENT, "(11) 95555-5555", "antigo@email.com", null));

            assertThat(legado.getDocument()).isEqualTo(LEGACY_DOCUMENT);
            assertThat(legado.getPhone()).isEqualTo("(11) 95555-5555");
            verify(customerRepository).saveAndFlush(legado);
            verify(customerRepository, never()).findByOrganizationIdAndDocument(any(), any());
        }

        @Test
        void legadoInvalidoComMascaraEhPreservadoAoAtualizarEmailEObservacoes() {
            // Cliente não tem endereço no cadastro (V2): e-mail e observações são os demais campos editáveis.
            service.update(ADMIN, CUSTOMER_ID,
                    new CustomerRequest("Cliente Antigo", "123.456.789-00", null, "novo@email.com", "Entregar no portão"));

            assertThat(legado.getDocument()).isEqualTo(LEGACY_DOCUMENT);
            assertThat(legado.getEmail()).isEqualTo("novo@email.com");
            assertThat(legado.getNotes()).isEqualTo("Entregar no portão");
        }

        @Test
        void trocarParaOutroDocumentoInvalidoEhRecusado() {
            assertThatThrownBy(() -> service.update(ADMIN, CUSTOMER_ID, request("Cliente Antigo", "111.444.777-00")))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("CPF inválido");

            assertThat(legado.getDocument()).isEqualTo(LEGACY_DOCUMENT);
            verify(customerRepository, never()).saveAndFlush(any());
        }

        @Test
        void trocarParaDocumentoValidoNormalizaEVerificaDuplicidade() {
            when(customerRepository.findByOrganizationIdAndDocument(ORG, "11144477735")).thenReturn(Optional.empty());

            service.update(ADMIN, CUSTOMER_ID, request("Cliente Antigo", "111.444.777-35"));

            assertThat(legado.getDocument()).isEqualTo("11144477735");
            verify(customerRepository).findByOrganizationIdAndDocument(ORG, "11144477735");
        }

        @Test
        void documentoValidoSemAlteracaoEhMantido() {
            // Cliente do setUp: CPF válido 12345678909, reenviado com máscara.
            when(customerRepository.findByOrganizationIdAndId(ORG, CUSTOMER_ID)).thenReturn(Optional.of(customer));

            service.update(ADMIN, CUSTOMER_ID,
                    new CustomerRequest("Maria", "123.456.789-09", "(11) 97777-7777", null, null));

            assertThat(customer.getDocument()).isEqualTo("12345678909");
            assertThat(customer.getPhone()).isEqualTo("(11) 97777-7777");
            verify(customerRepository, never()).findByOrganizationIdAndDocument(any(), any());
        }
    }

    // ------------------------------------------------------------------
    // Limites dos campos (colunas de customers, V2)
    // ------------------------------------------------------------------

    @Nested
    class LimitesDosCampos {

        @Test
        void nomeNoLimiteEhAceito() {
            Customer novo = service.create(ADMIN, request("a".repeat(150), null));

            assertThat(novo.getName()).hasSize(150);
        }

        @Test
        void nomeAcimaDoLimiteRetornaErroEspecifico() {
            assertThatThrownBy(() -> service.create(ADMIN, request("a".repeat(151), null)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Nome do cliente deve ter no máximo 150 caracteres.");
            verify(customerRepository, never()).saveAndFlush(any());
        }

        @Test
        void nomeAusenteRetornaErroEspecifico() {
            assertThatThrownBy(() -> service.create(ADMIN, request("   ", null)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Informe o nome do cliente.");
            assertThatThrownBy(() -> service.update(ADMIN, CUSTOMER_ID, request(null, null)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Informe o nome do cliente.");
            verify(customerRepository, never()).saveAndFlush(any());
        }

        @Test
        void telefoneEEmailRespeitamOsLimites() {
            service.create(ADMIN, new CustomerRequest("Ana", null, "1".repeat(30), "e".repeat(255), null));

            assertThatThrownBy(() -> service.create(ADMIN,
                    new CustomerRequest("Ana", null, "1".repeat(31), null, null)))
                    .hasMessage("Telefone do cliente deve ter no máximo 30 caracteres.");
            assertThatThrownBy(() -> service.create(ADMIN,
                    new CustomerRequest("Ana", null, null, "e".repeat(256), null)))
                    .hasMessage("E-mail do cliente deve ter no máximo 255 caracteres.");
        }

        @Test
        void clienteNovoDoPedidoTambemRespeitaOsLimites() {
            assertThatThrownBy(() -> service.resolveForOrder(ORG,
                    new CustomerData("a".repeat(151), null, null, null)))
                    .hasMessage("Nome do cliente deve ter no máximo 150 caracteres.");
        }
    }

    private static DataIntegrityViolationException duplicateDocumentViolation() {
        return new DataIntegrityViolationException("duplicate key",
                new ConstraintViolationException("duplicate key", new SQLException(), "uq_customers_document"));
    }

    private static CustomerRequest request(String name, String document) {
        return new CustomerRequest(name, document, null, null, null);
    }

    private static Customer existingCustomer(UUID id, String name, String document, String phone, String email) {
        Customer customer = Customer.newForOrganization(ORG);
        ReflectionTestUtils.setField(customer, "id", id);
        customer.setName(name);
        customer.setDocument(document);
        customer.setPhone(phone);
        customer.setEmail(email);
        return customer;
    }
}
