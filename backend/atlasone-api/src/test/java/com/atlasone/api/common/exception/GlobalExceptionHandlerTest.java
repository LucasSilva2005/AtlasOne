package com.atlasone.api.common.exception;

import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ProblemDetail;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void documentoDuplicadoDetectadoNoBancoViraConflitoEspecifico() {
        ProblemDetail problem = handler.handleDataIntegrity(violation("uq_customers_document"));

        assertThat(problem.getStatus()).isEqualTo(409);
        assertThat(problem.getDetail()).isEqualTo("Já existe um cliente com este documento.");
    }

    @Test
    void pedidoExternoDuplicadoViraConflito() {
        ProblemDetail problem = handler.handleDataIntegrity(violation("uq_orders_external_id"));

        assertThat(problem.getStatus()).isEqualTo(409);
        assertThat(problem.getDetail()).contains("identificador externo");
    }

    @Test
    void violacaoDesconhecidaNaoExpoeDetalhesDoBanco() {
        ProblemDetail problem = handler.handleDataIntegrity(
                new DataIntegrityViolationException("ERROR: insert violates fk_secret_table (id)=(123)"));

        assertThat(problem.getStatus()).isEqualTo(409);
        assertThat(problem.getDetail()).doesNotContain("fk_secret_table").doesNotContain("123");
    }

    @Test
    void clienteInexistenteViraNaoEncontrado() {
        assertThat(handler.handleNotFound(new ResourceNotFoundException("Cliente não encontrado.")).getStatus())
                .isEqualTo(404);
    }

    private static DataIntegrityViolationException violation(String constraint) {
        return new DataIntegrityViolationException("duplicate key",
                new ConstraintViolationException("duplicate key", new SQLException(), constraint));
    }
}
