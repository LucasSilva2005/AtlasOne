package com.atlasone.api.auth.controller;

import com.atlasone.api.auth.dto.LoginResponse;
import com.atlasone.api.auth.exception.InvalidRefreshTokenException;
import com.atlasone.api.auth.exception.LoginRateLimitedException;
import com.atlasone.api.auth.exception.RefreshTokenReuseException;
import com.atlasone.api.auth.service.AuthService;
import com.atlasone.api.common.exception.GlobalExceptionHandler;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Códigos HTTP e corpos dos endpoints de autenticação (sem banco). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuthControllerHttpTest {

    private static final String LOGIN_BODY =
            "{\"organizationSlug\":\"acme\",\"email\":\"ana@acme.com\",\"password\":\"senha\"}";

    @Mock private AuthService authService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new AuthController(authService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void loginValidoRetorna200ComTokensEUsaOIpDaConexao() throws Exception {
        when(authService.login(any(), anyString()))
                .thenReturn(new LoginResponse("access", "refresh", "Bearer", 900));

        mockMvc.perform(json(post("/api/v1/auth/login"), LOGIN_BODY)
                        .with(request -> {
                            request.setRemoteAddr("203.0.113.10");
                            return request;
                        })
                        .header("X-Forwarded-For", "1.2.3.4"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("access"))
                .andExpect(jsonPath("$.refreshToken").value("refresh"));

        // O cabeçalho X-Forwarded-For não é usado diretamente.
        verify(authService).login(any(), eq("203.0.113.10"));
    }

    @Test
    void credenciaisInvalidasRetornam401() throws Exception {
        when(authService.login(any(), anyString())).thenThrow(new BadCredentialsException("Credenciais inválidas."));

        mockMvc.perform(json(post("/api/v1/auth/login"), LOGIN_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").value("Credenciais inválidas."));
    }

    @Test
    void loginBloqueadoRetorna429ComRetryAfter() throws Exception {
        when(authService.login(any(), anyString())).thenThrow(new LoginRateLimitedException(120));

        mockMvc.perform(json(post("/api/v1/auth/login"), LOGIN_BODY))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "120"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.detail").value(LoginRateLimitedException.MESSAGE));
    }

    @Test
    void loginSemCamposObrigatoriosRetorna400() throws Exception {
        mockMvc.perform(json(post("/api/v1/auth/login"), "{\"organizationSlug\":\"\",\"email\":\"x\"}"))
                .andExpect(status().isBadRequest());

        verify(authService, never()).login(any(), anyString());
    }

    @Test
    void refreshInvalidoOuExpiradoRetorna401() throws Exception {
        when(authService.refresh("velho")).thenThrow(new InvalidRefreshTokenException());

        mockMvc.perform(json(post("/api/v1/auth/refresh"), "{\"refreshToken\":\"velho\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(InvalidRefreshTokenException.MESSAGE));
    }

    @Test
    void refreshReutilizadoRetorna401ComAMesmaMensagem() throws Exception {
        when(authService.refresh("velho")).thenThrow(new RefreshTokenReuseException());

        mockMvc.perform(json(post("/api/v1/auth/refresh"), "{\"refreshToken\":\"velho\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(InvalidRefreshTokenException.MESSAGE));
    }

    @Test
    void logoutRetorna204ERevogaASessao() throws Exception {
        mockMvc.perform(json(post("/api/v1/auth/logout"), "{\"refreshToken\":\"refresh\"}"))
                .andExpect(status().isNoContent());

        verify(authService).logout("refresh");
    }

    @Test
    void logoutRepetidoOuComTokenDesconhecidoTambemRetorna204() throws Exception {
        mockMvc.perform(json(post("/api/v1/auth/logout"), "{\"refreshToken\":\"desconhecido\"}"))
                .andExpect(status().isNoContent());
        mockMvc.perform(json(post("/api/v1/auth/logout"), "{\"refreshToken\":\"desconhecido\"}"))
                .andExpect(status().isNoContent());

        verify(authService, times(2)).logout("desconhecido");
    }

    @Test
    void logoutSemTokenRetorna400() throws Exception {
        mockMvc.perform(json(post("/api/v1/auth/logout"), "{\"refreshToken\":\"\"}"))
                .andExpect(status().isBadRequest());

        verify(authService, never()).logout(anyString());
    }

    @Test
    void falhaInternaNoLogoutNaoViraFalsoSucesso() {
        doThrow(new IllegalStateException("banco indisponível")).when(authService).logout("refresh");

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        mockMvc.perform(json(post("/api/v1/auth/logout"), "{\"refreshToken\":\"refresh\"}")))
                .hasCauseInstanceOf(IllegalStateException.class);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder builder, String body) {
        return builder.contentType(MediaType.APPLICATION_JSON).content(body);
    }
}
