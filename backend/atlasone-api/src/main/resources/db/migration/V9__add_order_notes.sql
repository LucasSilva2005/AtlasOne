-- V9: Adiciona observações aos pedidos

ALTER TABLE orders
    ADD COLUMN notes TEXT;