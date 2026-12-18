package com.atlasone.api.common.exception;

import com.atlasone.api.auth.exception.InvalidRefreshTokenException;
import com.atlasone.api.auth.exception.LoginRateLimitedException;
import com.atlasone.api.auth.exception.RefreshTokenReuseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ResourceNotFoundException.class)
    public ProblemDetail handleNotFound(ResourceNotFoundException exception) {
        return ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND,
                exception.getMessage());
    }

    @ExceptionHandler(BusinessConflictException.class)
    public ProblemDetail handleConflict(BusinessConflictException exception) {
        return ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT,
                exception.getMessage());
    }

    /**
     * Violações de integridade que escaparam das verificações da aplicação
     * (ex.: duas gravações simultâneas). A transação já foi desfeita; a resposta não
     * expõe detalhes internos do banco.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail handleDataIntegrity(DataIntegrityViolationException exception) {
        if (DataIntegrityErrors.isDuplicateCustomerDocument(exception)) {
            return ProblemDetail.forStatusAndDetail(
                    HttpStatus.CONFLICT,
                    DataIntegrityErrors.DUPLICATE_CUSTOMER_DOCUMENT_MESSAGE);
        }

        if (DataIntegrityErrors.isDuplicateOrderExternalId(exception)) {
            return ProblemDetail.forStatusAndDetail(
                    HttpStatus.CONFLICT,
                    DataIntegrityErrors.DUPLICATE_ORDER_EXTERNAL_ID_MESSAGE);
        }

        log.warn("Violação de integridade não mapeada: {}", ConstraintNames.find(exception));

        return ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT,
                "A operação conflita com dados já existentes e não foi gravada.");
    }

    /**
     * Token sem identificação válida do usuário (ex.: sem "sub"). Exceções lançadas pelo
     * filtro JWT continuam tratadas pelo Spring Security; aqui chegam as dos controllers.
     */
    @ExceptionHandler(AuthenticationException.class)
    public ProblemDetail handleUnauthorized(AuthenticationException exception) {
        return ProblemDetail.forStatusAndDetail(
                HttpStatus.UNAUTHORIZED,
                exception.getMessage());
    }

    /**
     * Refresh token inválido, expirado, de conta inativa ou reutilizado: sempre 401 com a
     * mesma mensagem, para não revelar o motivo. A revogação correspondente já foi gravada
     * antes de a exceção ser lançada (ver RefreshTokenService).
     */
    @ExceptionHandler({InvalidRefreshTokenException.class, RefreshTokenReuseException.class})
    public ProblemDetail handleInvalidRefreshToken(RuntimeException exception) {
        return ProblemDetail.forStatusAndDetail(
                HttpStatus.UNAUTHORIZED,
                InvalidRefreshTokenException.MESSAGE);
    }

    @ExceptionHandler(LoginRateLimitedException.class)
    public ResponseEntity<ProblemDetail> handleLoginRateLimited(LoginRateLimitedException exception) {
        return ResponseEntity
                .status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(exception.getRetryAfterSeconds()))
                .body(ProblemDetail.forStatusAndDetail(
                        HttpStatus.TOO_MANY_REQUESTS,
                        LoginRateLimitedException.MESSAGE));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ProblemDetail handleForbidden(AccessDeniedException exception) {
        return ProblemDetail.forStatusAndDetail(
                HttpStatus.FORBIDDEN,
                exception.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleBadRequest(IllegalArgumentException exception) {
        return ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                exception.getMessage());
    }
}
