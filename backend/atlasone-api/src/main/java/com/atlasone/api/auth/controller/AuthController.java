package com.atlasone.api.auth.controller;

import com.atlasone.api.auth.dto.LoginRequest;
import com.atlasone.api.auth.dto.LoginResponse;
import com.atlasone.api.auth.dto.RefreshTokenRequest;
import com.atlasone.api.auth.service.AuthService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest
    ) {
        LoginResponse response = authService.login(
                request,
                httpRequest.getRemoteAddr()
        );
        return ResponseEntity.ok(response);
    }

    @PostMapping("/refresh")
    public ResponseEntity<LoginResponse> refresh(
            @Valid @RequestBody RefreshTokenRequest request
    ) {
        LoginResponse response = authService.refresh(
                request.refreshToken()
        );

        return ResponseEntity.ok(response);
    }

    /**
     * Encerra a sessão do refresh token informado. Não exige access token (ele pode já
     * ter expirado) e responde 204 sempre, exista ou não o token, sem revelar qual foi o
     * caso. Access tokens já emitidos continuam válidos até expirar (no máximo 15 minutos).
     */
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @Valid @RequestBody RefreshTokenRequest request
    ) {
        authService.logout(request.refreshToken());
        return ResponseEntity.noContent().build();
    }
}
