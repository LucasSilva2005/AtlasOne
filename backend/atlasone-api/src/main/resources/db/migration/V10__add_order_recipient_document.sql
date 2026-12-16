-- V10: Documento do destinatário no snapshot do pedido
--
-- O pedido guarda os próprios dados do destinatário (recipient_name, recipient_phone,
-- recipient_email e endereço), independentes do cadastro do cliente. Faltava o CPF/CNPJ.
--
-- Formato gravado: sempre normalizado pela aplicação (TaxDocuments), sem máscara e com
-- letras em maiúsculas:
--   CPF  -> 11 dígitos
--   CNPJ -> 12 caracteres alfanuméricos (A-Z, 0-9) + 2 dígitos verificadores
-- O tipo do documento é deduzido do formato, por isso não há coluna de tipo.
--
-- Pedidos já existentes ficam com NULL: o documento do destinatário no momento do pedido
-- não foi registrado, e copiar o documento atual do cliente não representaria esse momento.

ALTER TABLE orders
    ADD COLUMN recipient_document VARCHAR(14);

-- Garante no banco o formato normalizado (os dígitos verificadores são validados na aplicação).
ALTER TABLE orders
    ADD CONSTRAINT chk_orders_recipient_document_format
        CHECK (
            recipient_document IS NULL
            OR recipient_document ~ '^([0-9]{11}|[A-Z0-9]{12}[0-9]{2})$'
        );

COMMENT ON COLUMN orders.recipient_document IS
    'CPF (11 dígitos) ou CNPJ, inclusive alfanumérico (14 caracteres), do destinatário no momento do pedido. Normalizado, sem máscara.';
