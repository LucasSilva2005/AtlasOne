package com.atlasone.api.common.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;

import static org.assertj.core.api.Assertions.assertThat;

class ProblemDetailSecurityHandlersTest {

    @Test
    void naoAutenticadoRetorna401ComProblemDetailECabecalhoBearer() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        ProblemDetailSecurityHandlers.authenticationEntryPoint().commence(
                new MockHttpServletRequest("GET", "/api/v1/orders"),
                response,
                new BadCredentialsException("assinatura do token \"xyz\" inválida"));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(response.getHeader("WWW-Authenticate")).startsWith("Bearer");
        assertThat(response.getContentAsString())
                .contains("\"status\":401")
                .contains(ProblemDetailSecurityHandlers.UNAUTHORIZED_DETAIL)
                .doesNotContain("xyz");
    }

    @Test
    void acessoNegadoRetorna403ComProblemDetail() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        ProblemDetailSecurityHandlers.accessDeniedHandler().handle(
                new MockHttpServletRequest("GET", "/api/v1/orders"),
                response,
                new AccessDeniedException("detalhe interno"));

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(response.getContentAsString())
                .contains("\"status\":403")
                .contains(ProblemDetailSecurityHandlers.FORBIDDEN_DETAIL)
                .doesNotContain("detalhe interno");
    }
}
