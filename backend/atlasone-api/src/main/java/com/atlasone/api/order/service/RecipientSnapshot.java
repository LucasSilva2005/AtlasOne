package com.atlasone.api.order.service;

import com.atlasone.api.common.document.TaxDocuments;
import com.atlasone.api.common.validation.InputLimits;
import com.atlasone.api.customer.entity.Customer;
import com.atlasone.api.order.dto.OrderRequest;
import com.atlasone.api.order.entity.Order;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Dados do destinatário guardados no próprio pedido (snapshot operacional), independentes
 * do cadastro do cliente: nome, CPF/CNPJ, telefone, e-mail e endereço.
 */
record RecipientSnapshot(
        String name,
        String document,
        String phone,
        String email,
        String postalCode,
        String street,
        String addressNumber,
        String complement,
        String neighborhood,
        String city,
        String state,
        String countryCode) {

    /** Nomes usados no histórico. São registrados só os nomes dos campos, nunca os valores. */
    static final String NAME = "name";
    static final String DOCUMENT = "document";
    static final String PHONE = "phone";
    static final String EMAIL = "email";
    static final String ADDRESS = "address";

    /** Lê o snapshot enviado na requisição; o documento é normalizado e validado (TaxDocuments). */
    static RecipientSnapshot from(OrderRequest request) {
        return read(request, TaxDocuments.normalize(request.recipientDocument()));
    }

    /**
     * Snapshot enviado na edição. Um documento reenviado sem alteração (com ou sem máscara) é
     * mantido como gravado, sem nova validação, para que a correção de outros campos não falhe
     * por causa de um documento antigo. Documento novo ou alterado passa pela validação completa.
     */
    static RecipientSnapshot forUpdate(OrderRequest request, RecipientSnapshot current) {
        String document = sameDocument(current.document(), request.recipientDocument())
                ? current.document()
                : TaxDocuments.normalize(request.recipientDocument());

        return read(request, document);
    }

    private static RecipientSnapshot read(OrderRequest request, String document) {
        RecipientSnapshot snapshot = new RecipientSnapshot(
                blankToNull(request.recipientName()),
                document,
                blankToNull(request.recipientPhone()),
                blankToNull(request.recipientEmail()),
                blankToNull(request.postalCode()),
                blankToNull(request.street()),
                blankToNull(request.addressNumber()),
                blankToNull(request.complement()),
                blankToNull(request.neighborhood()),
                blankToNull(request.city()),
                blankToNull(request.state()),
                normalizeCountry(request.countryCode()));

        snapshot.validateLengths();
        return snapshot;
    }

    /** Limites das colunas de orders (V2, V4 e V10), com mensagem específica (400). */
    private void validateLengths() {
        InputLimits.requireMaxLength(name, 150, "Nome do destinatário");
        InputLimits.requireMaxLength(phone, 30, "Telefone do destinatário");
        InputLimits.requireMaxLength(email, 255, "E-mail do destinatário");
        InputLimits.requireMaxLength(postalCode, 15, "CEP");
        InputLimits.requireMaxLength(street, 200, "Rua");
        InputLimits.requireMaxLength(addressNumber, 30, "Número do endereço");
        InputLimits.requireMaxLength(complement, 100, "Complemento");
        InputLimits.requireMaxLength(neighborhood, 100, "Bairro");
        InputLimits.requireMaxLength(city, 100, "Cidade");
        InputLimits.requireMaxLength(state, 100, "Estado");

        if (!COUNTRY_CODE.matcher(countryCode).matches()) {
            throw new IllegalArgumentException(
                    "País deve ser informado com 2 letras (ex.: BR).");
        }
    }

    private static final Pattern COUNTRY_CODE = Pattern.compile("[A-Z]{2}");

    /** Compara documentos ignorando só a máscara (separadores e maiúsculas/minúsculas). */
    private static boolean sameDocument(String stored, String informed) {
        String current = stored == null || stored.isBlank() ? null : TaxDocuments.normalizeCnpj(stored);
        String received = informed == null || informed.isBlank() ? null : TaxDocuments.normalizeCnpj(informed);
        return Objects.equals(current, received);
    }

    static RecipientSnapshot of(Order order) {
        return new RecipientSnapshot(
                order.getRecipientName(),
                order.getRecipientDocument(),
                order.getRecipientPhone(),
                order.getRecipientEmail(),
                order.getPostalCode(),
                order.getStreet(),
                order.getAddressNumber(),
                order.getComplement(),
                order.getNeighborhood(),
                order.getCity(),
                order.getState(),
                order.getCountryCode());
    }

    /**
     * Somente na criação: completa os campos não informados com os dados do cliente.
     * O cliente não tem endereço no cadastro, então o endereço vem só da requisição.
     */
    RecipientSnapshot withCustomerDefaults(String customerName, String customerDocument,
                                           String customerPhone, String customerEmail) {
        return new RecipientSnapshot(
                name != null ? name : customerName,
                document != null ? document : validCustomerDocument(customerDocument),
                phone != null ? phone : customerPhone,
                email != null ? email : customerEmail,
                postalCode, street, addressNumber, complement, neighborhood, city, state, countryCode);
    }

    /**
     * Documento do cadastro copiado para o pedido: normalizado (sem máscara) quando válido.
     * Clientes antigos podem ter documento gravado antes da validação; nesse caso o pedido
     * fica sem documento, sem erro e sem alterar o cadastro do cliente.
     */
    private static String validCustomerDocument(String customerDocument) {
        try {
            return TaxDocuments.normalize(customerDocument);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    RecipientSnapshot withCustomerDefaults(Customer customer) {
        return withCustomerDefaults(
                customer.getName(), customer.getDocument(), customer.getPhone(), customer.getEmail());
    }

    /** Campos alterados em relação ao snapshot anterior (o endereço conta como um único campo). */
    List<String> changedFieldsFrom(RecipientSnapshot before) {
        List<String> fields = new ArrayList<>();

        if (!Objects.equals(name, before.name)) fields.add(NAME);
        if (!Objects.equals(document, before.document)) fields.add(DOCUMENT);
        if (!Objects.equals(phone, before.phone)) fields.add(PHONE);
        if (!Objects.equals(email, before.email)) fields.add(EMAIL);

        boolean addressChanged = !Objects.equals(postalCode, before.postalCode)
                || !Objects.equals(street, before.street)
                || !Objects.equals(addressNumber, before.addressNumber)
                || !Objects.equals(complement, before.complement)
                || !Objects.equals(neighborhood, before.neighborhood)
                || !Objects.equals(city, before.city)
                || !Objects.equals(state, before.state)
                || !Objects.equals(countryCode, before.countryCode);

        if (addressChanged) fields.add(ADDRESS);

        return fields;
    }

    void applyTo(Order order) {
        order.setRecipientName(name);
        order.setRecipientDocument(document);
        order.setRecipientPhone(phone);
        order.setRecipientEmail(email);
        order.setPostalCode(postalCode);
        order.setStreet(street);
        order.setAddressNumber(addressNumber);
        order.setComplement(complement);
        order.setNeighborhood(neighborhood);
        order.setCity(city);
        order.setState(state);
        order.setCountryCode(countryCode);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String normalizeCountry(String countryCode) {
        return countryCode == null || countryCode.isBlank()
                ? "BR"
                : countryCode.trim().toUpperCase(Locale.ROOT);
    }
}
