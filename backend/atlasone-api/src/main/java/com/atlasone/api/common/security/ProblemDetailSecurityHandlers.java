package com.atlasone.api.common.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Respostas 401 e 403 geradas pela cadeia de segurança (antes dos controllers) no mesmo
 * formato ProblemDetail usado pelo GlobalExceptionHandler. O cabeçalho WWW-Authenticate
 * continua sendo definido pelos handlers padrão de Bearer token.
 *
 * O corpo usa mensagens fixas: nada da exceção (que pode descrever o token) é exposto.
 */
public final class ProblemDetailSecurityHandlers {

    static final String UNAUTHORIZED_DETAIL = "Autenticação necessária ou token inválido.";
    static final String FORBIDDEN_DETAIL = "Acesso negado.";

    private ProblemDetailSecurityHandlers() {
    }

    public static AuthenticationEntryPoint authenticationEntryPoint() {
        BearerTokenAuthenticationEntryPoint bearer = new BearerTokenAuthenticationEntryPoint();

        return (HttpServletRequest request, HttpServletResponse response,
                AuthenticationException exception) -> {
            bearer.commence(request, response, exception);
            writeProblem(response, HttpStatus.UNAUTHORIZED, UNAUTHORIZED_DETAIL);
        };
    }

    public static AccessDeniedHandler accessDeniedHandler() {
        BearerTokenAccessDeniedHandler bearer = new BearerTokenAccessDeniedHandler();

        return (HttpServletRequest request, HttpServletResponse response,
                AccessDeniedException exception) -> {
            bearer.handle(request, response, exception);
            writeProblem(response, HttpStatus.FORBIDDEN, FORBIDDEN_DETAIL);
        };
    }

    private static void writeProblem(
            HttpServletResponse response,
            HttpStatus status,
            String detail
    ) throws IOException {
        if (response.isCommitted()) {
            return;
        }

        response.setStatus(status.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);

        // Valores fixos e sem aspas: não há conteúdo do usuário para escapar.
        response.getWriter().write(
                "{\"type\":\"about:blank\",\"title\":\"" + status.getReasonPhrase()
                        + "\",\"status\":" + status.value()
                        + ",\"detail\":\"" + detail + "\"}");
    }
}
