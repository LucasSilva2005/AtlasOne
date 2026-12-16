package com.atlasone.api.customer.service;

import com.atlasone.api.common.document.TaxDocuments;
import com.atlasone.api.common.exception.DataIntegrityErrors;
import com.atlasone.api.common.exception.DuplicateDocumentException;
import com.atlasone.api.common.exception.ResourceNotFoundException;
import com.atlasone.api.common.security.AuthenticatedUser;
import com.atlasone.api.common.validation.InputLimits;
import com.atlasone.api.customer.dto.CustomerData;
import com.atlasone.api.customer.dto.CustomerLookupResponse;
import com.atlasone.api.customer.dto.CustomerRequest;
import com.atlasone.api.customer.entity.Customer;
import com.atlasone.api.customer.repository.CustomerRepository;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
@Transactional
public class CustomerService {

    private static final String MANAGER_ONLY_MESSAGE =
            "Somente administradores e operadores podem consultar ou gerenciar clientes.";

    /** Limites das colunas de customers (V2). */
    private static final int NAME_MAX = 150;
    private static final int PHONE_MAX = 30;
    private static final int EMAIL_MAX = 255;

    private final CustomerRepository customerRepository;

    public CustomerService(CustomerRepository customerRepository) {
        this.customerRepository = customerRepository;
    }

    @Transactional(readOnly = true)
    public List<Customer> findAll(AuthenticatedUser actor) {
        requireCustomerManager(actor);

        return customerRepository
                .findAllByOrganizationIdOrderByNameAsc(actor.organizationId());
    }

    @Transactional(readOnly = true)
    public Customer findById(AuthenticatedUser actor, UUID customerId) {
        requireCustomerManager(actor);

        return getCustomer(actor.organizationId(), customerId);
    }

    /**
     * Cadastra um cliente na organização do usuário. O id é gerado pelo servidor e o corpo
     * da requisição não controla organização, status nem datas.
     */
    public Customer create(AuthenticatedUser actor, CustomerRequest request) {
        requireCustomerManager(actor);

        CustomerFields fields = CustomerFields.of(request);
        UUID organizationId = actor.organizationId();

        String document = normalizeDocument(request.document());

        if (document != null &&
                customerRepository
                        .findByOrganizationIdAndDocument(organizationId, document)
                        .isPresent()) {
            throw new DuplicateDocumentException(
                    DataIntegrityErrors.DUPLICATE_CUSTOMER_DOCUMENT_MESSAGE);
        }

        Customer customer = Customer.newForOrganization(organizationId);
        customer.setName(fields.name());
        customer.setDocument(document);
        customer.setPhone(fields.phone());
        customer.setEmail(fields.email());
        customer.setNotes(fields.notes());

        return saveCustomer(customer);
    }

    /**
     * Atualiza um cliente da organização do usuário. O cliente é carregado por id e
     * organização: cliente de outra organização é tratado como inexistente (404).
     *
     * <p>Documento: um documento novo ou alterado passa pela validação completa. Um documento
     * já gravado e reenviado sem alteração (com ou sem máscara) é mantido como está, mesmo que
     * seja um cadastro antigo com dígito verificador inválido, para que a edição de outros
     * campos não falhe por causa dele.</p>
     */
    public Customer update(
            AuthenticatedUser actor,
            UUID customerId,
            CustomerRequest request) {

        requireCustomerManager(actor);

        CustomerFields fields = CustomerFields.of(request);
        UUID organizationId = actor.organizationId();

        Customer customer = getCustomer(organizationId, customerId);

        String document = customer.getDocument();

        if (!sameDocument(customer.getDocument(), request.document())) {
            document = normalizeDocument(request.document());

            if (document != null) {
                customerRepository
                        .findByOrganizationIdAndDocument(organizationId, document)
                        .filter(existing -> !existing.getId().equals(customerId))
                        .ifPresent(existing -> {
                            throw new DuplicateDocumentException(
                                    "Já existe outro cliente com este documento.");
                        });
            }
        }

        customer.setName(fields.name());
        customer.setDocument(document);
        customer.setPhone(fields.phone());
        customer.setEmail(fields.email());
        customer.setNotes(fields.notes());

        return saveCustomer(customer);
    }

    // ------------------------------------------------------------------
    // Busca por documento (formulário de pedido)
    // ------------------------------------------------------------------

    /**
     * Cliente da organização do usuário com o CPF/CNPJ informado (com ou sem máscara).
     * Não altera nada. Cliente de outra organização é tratado como inexistente.
     */
    @Transactional(readOnly = true)
    public CustomerLookupResponse findByDocument(AuthenticatedUser actor, String rawDocument) {
        requireCustomerManager(actor);

        String document = normalizeDocument(rawDocument);

        if (document == null) {
            throw new IllegalArgumentException("Informe o CPF ou CNPJ.");
        }

        Customer customer = customerRepository
                .findByOrganizationIdAndDocument(actor.organizationId(), document)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Nenhum cliente cadastrado com este documento."));

        return new CustomerLookupResponse(
                customer.getId(),
                customer.getName(),
                customer.getDocument(),
                customer.getPhone(),
                customer.getEmail());
    }

    // ------------------------------------------------------------------
    // Cliente informado na criação de um pedido
    // ------------------------------------------------------------------

    /**
     * Decide qual cliente o pedido em criação usará, sem gravar nem alterar nada:
     * - se já existe cliente da organização com o mesmo documento, ele é associado
     *   e o cadastro dele NÃO é alterado;
     * - senão, um novo cliente será cadastrado com os dados informados.
     * O pedido nunca atualiza um cadastro existente.
     */
    @Transactional(readOnly = true)
    public CustomerResolution resolveForOrder(UUID organizationId, CustomerData data) {
        if (data == null || data.name() == null || data.name().isBlank()) {
            throw new IllegalArgumentException("Informe o nome do cliente.");
        }

        InputLimits.requireMaxLength(data.name().trim(), NAME_MAX, "Nome do cliente");
        InputLimits.requireMaxLength(blankToNull(data.phone()), PHONE_MAX, "Telefone do cliente");
        InputLimits.requireMaxLength(blankToNull(data.email()), EMAIL_MAX, "E-mail do cliente");

        String document = normalizeDocument(data.document());

        Customer existing = document == null
                ? null
                : customerRepository
                        .findByOrganizationIdAndDocument(organizationId, document)
                        .orElse(null);

        return new CustomerResolution(
                existing,
                data.name().trim(),
                document,
                blankToNull(data.phone()),
                blankToNull(data.email()));
    }

    /**
     * Grava o resultado de {@link #resolveForOrder}: cadastra o cliente novo ou apenas
     * devolve o cliente existente, sem alterá-lo. Participa da transação de quem chama:
     * se o pedido falhar depois, o cadastro criado é desfeito junto.
     */
    public Customer applyForOrder(UUID organizationId, CustomerResolution resolution) {
        if (!resolution.isNew()) {
            return resolution.existing();
        }

        Customer customer = Customer.newForOrganization(organizationId);
        customer.setName(resolution.name());
        customer.setDocument(resolution.document());
        customer.setPhone(resolution.phone());
        customer.setEmail(resolution.email());

        return saveCustomer(customer);
    }

    // ------------------------------------------------------------------
    // Auxiliares
    // ------------------------------------------------------------------

    private void requireCustomerManager(AuthenticatedUser actor) {
        if (actor == null || !actor.canManageCustomers()) {
            throw new AccessDeniedException(MANAGER_ONLY_MESSAGE);
        }
    }

    private Customer getCustomer(UUID organizationId, UUID customerId) {
        return customerRepository
                .findByOrganizationIdAndId(organizationId, customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Cliente não encontrado."));
    }

    /**
     * Grava e envia ao banco na hora (flush), para que um documento duplicado gravado por
     * outra transação ao mesmo tempo seja detectado aqui. A exceção desfaz a transação
     * inteira, inclusive o pedido quando a gravação faz parte de uma operação de pedido.
     */
    private Customer saveCustomer(Customer customer) {
        try {
            return customerRepository.saveAndFlush(customer);
        } catch (DataIntegrityViolationException exception) {
            if (DataIntegrityErrors.isDuplicateCustomerDocument(exception)) {
                throw new DuplicateDocumentException(
                        DataIntegrityErrors.DUPLICATE_CUSTOMER_DOCUMENT_MESSAGE);
            }

            throw exception;
        }
    }

    /**
     * Compara o documento gravado com o informado ignorando apenas a máscara (separadores e
     * maiúsculas/minúsculas). Não valida: serve para detectar se houve alteração real.
     */
    private static boolean sameDocument(String stored, String informed) {
        String current = stored == null || stored.isBlank() ? null : TaxDocuments.normalizeCnpj(stored);
        String received = informed == null || informed.isBlank() ? null : TaxDocuments.normalizeCnpj(informed);
        return Objects.equals(current, received);
    }

    /** Campos de texto do cadastro, aparados e validados pelos limites das colunas (V2). */
    private record CustomerFields(String name, String phone, String email, String notes) {

        static CustomerFields of(CustomerRequest request) {
            if (request == null) {
                throw new IllegalArgumentException("Dados do cliente não informados.");
            }

            String name = blankToNull(request.name());
            String phone = blankToNull(request.phone());
            String email = blankToNull(request.email());

            InputLimits.requireText(name, NAME_MAX, "Nome do cliente", "Informe o nome do cliente.");
            InputLimits.requireMaxLength(phone, PHONE_MAX, "Telefone do cliente");
            InputLimits.requireMaxLength(email, EMAIL_MAX, "E-mail do cliente");

            return new CustomerFields(name, phone, email, blankToNull(request.notes()));
        }
    }

    /** CPF ou CNPJ (inclusive alfanumérico) normalizado e validado; null quando vazio. */
    private static String normalizeDocument(String document) {
        return TaxDocuments.normalize(document);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
