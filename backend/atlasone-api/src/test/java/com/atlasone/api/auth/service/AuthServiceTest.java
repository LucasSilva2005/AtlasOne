package com.atlasone.api.auth.service;

import com.atlasone.api.auth.dto.LoginRequest;
import com.atlasone.api.auth.dto.LoginResponse;
import com.atlasone.api.auth.exception.InvalidRefreshTokenException;
import com.atlasone.api.auth.exception.LoginRateLimitedException;
import com.atlasone.api.auth.exception.RefreshTokenReuseException;
import com.atlasone.api.common.security.JwtService;
import com.atlasone.api.organization.entity.Organization;
import com.atlasone.api.organization.repository.OrganizationRepository;
import com.atlasone.api.user.entity.AppUser;
import com.atlasone.api.user.repository.AppUserRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuthServiceTest {

    private static final UUID ORG = UUID.randomUUID();
    private static final String IP = "203.0.113.10";
    private static final String DUMMY_HASH = "hash-ficticio";

    @Mock private OrganizationRepository organizationRepository;
    @Mock private AppUserRepository userRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private JwtService jwtService;
    @Mock private RefreshTokenService refreshTokenService;

    private MutableClock clock;
    private AuthService authService;
    private AppUser user;

    @BeforeEach
    void setUp() {
        when(passwordEncoder.encode(anyString())).thenReturn(DUMMY_HASH);

        clock = new MutableClock(Instant.parse("2026-12-17T12:00:00Z"));
        LoginRateLimiter limiter = new LoginRateLimiter(5, 20, Duration.ofMinutes(15), 10_000, clock);

        authService = new AuthService(
                organizationRepository, userRepository, passwordEncoder,
                jwtService, refreshTokenService, limiter);

        Organization organization = new Organization("Acme", "acme", "active", null, null);
        ReflectionTestUtils.setField(organization, "id", ORG);

        user = new AppUser(ORG, "Ana", "ana@acme.com", "admin", "active", "hash-real", null, null);
        ReflectionTestUtils.setField(user, "id", UUID.randomUUID());

        when(organizationRepository.findBySlugAndStatus("acme", "active")).thenReturn(Optional.of(organization));
        when(userRepository.findByOrganizationIdAndEmailAndStatus(ORG, "ana@acme.com", "active"))
                .thenReturn(Optional.of(user));
        when(passwordEncoder.matches("senha-certa", "hash-real")).thenReturn(true);
        when(jwtService.generateAccessToken(user)).thenReturn("access");
        when(refreshTokenService.createRefreshToken(user)).thenReturn("refresh");
    }

    @Test
    void loginValidoNormalizaEmpresaEEmailEEmiteTokens() {
        LoginResponse response = authService.login(
                new LoginRequest("  ACME ", " Ana@Acme.com ", "senha-certa"), IP);

        assertThat(response.accessToken()).isEqualTo("access");
        assertThat(response.refreshToken()).isEqualTo("refresh");
        assertThat(response.tokenType()).isEqualTo("Bearer");
        assertThat(response.expiresIn()).isEqualTo(900);
    }

    @Test
    void senhaErradaRecusaSemCriarSessao() {
        assertThatThrownBy(() -> authService.login(login("senha-errada"), IP))
                .isInstanceOf(BadCredentialsException.class);

        verify(refreshTokenService, never()).createRefreshToken(any());
    }

    @Test
    void empresaInexistenteAindaVerificaSenhaContraHashFicticio() {
        assertThatThrownBy(() -> authService.login(
                new LoginRequest("nao-existe", "ana@acme.com", "qualquer"), IP))
                .isInstanceOf(BadCredentialsException.class)
                .hasMessage("Credenciais inválidas.");

        verify(passwordEncoder).matches("qualquer", DUMMY_HASH);
        verify(userRepository, never()).findByOrganizationIdAndEmailAndStatus(any(), anyString(), anyString());
    }

    @Test
    void usuarioInexistenteAindaVerificaSenhaContraHashFicticio() {
        assertThatThrownBy(() -> authService.login(
                new LoginRequest("acme", "ninguem@acme.com", "qualquer"), IP))
                .isInstanceOf(BadCredentialsException.class)
                .hasMessage("Credenciais inválidas.");

        verify(passwordEncoder).matches("qualquer", DUMMY_HASH);
    }

    @Test
    void hashFicticioNaoAceitaNenhumaSenhaMesmoQueOEncoderConfirme() {
        when(passwordEncoder.matches("qualquer", DUMMY_HASH)).thenReturn(true);

        assertThatThrownBy(() -> authService.login(
                new LoginRequest("acme", "ninguem@acme.com", "qualquer"), IP))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void depoisDeCincoFalhasOLoginEhBloqueadoSemVerificarSenha() {
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> authService.login(login("senha-errada"), IP))
                    .isInstanceOf(BadCredentialsException.class);
        }

        assertThatThrownBy(() -> authService.login(login("senha-certa"), IP))
                .isInstanceOf(LoginRateLimitedException.class);

        verify(passwordEncoder, times(5)).matches(eq("senha-errada"), anyString());
        verify(passwordEncoder, never()).matches(eq("senha-certa"), anyString());
        verify(refreshTokenService, never()).createRefreshToken(any());
    }

    @Test
    void loginLiberadoDepoisDaJanela() {
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> authService.login(login("senha-errada"), IP))
                    .isInstanceOf(BadCredentialsException.class);
        }

        clock.advance(Duration.ofMinutes(15));

        assertThat(authService.login(login("senha-certa"), IP).accessToken()).isEqualTo("access");
    }

    @Test
    void loginComSucessoZeraAsFalhasDaConta() {
        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> authService.login(login("senha-errada"), IP))
                    .isInstanceOf(BadCredentialsException.class);
        }

        authService.login(login("senha-certa"), IP);

        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> authService.login(login("senha-errada"), IP))
                    .isInstanceOf(BadCredentialsException.class);
        }
        assertThat(authService.login(login("senha-certa"), IP).accessToken()).isEqualTo("access");
    }

    @Test
    void refreshRotacionadoDevolveNovosTokens() {
        when(refreshTokenService.rotateRefreshToken("antigo"))
                .thenReturn(new RefreshOutcome.Rotated(user, "novo"));

        LoginResponse response = authService.refresh("antigo");

        assertThat(response.accessToken()).isEqualTo("access");
        assertThat(response.refreshToken()).isEqualTo("novo");
    }

    @Test
    void refreshReutilizadoViraExcecaoDeReuso() {
        when(refreshTokenService.rotateRefreshToken("antigo"))
                .thenReturn(new RefreshOutcome.Rejected(RefreshOutcome.Reason.REUSED));

        assertThatThrownBy(() -> authService.refresh("antigo"))
                .isInstanceOf(RefreshTokenReuseException.class);
        verifyNoInteractions(jwtService);
    }

    @ParameterizedTest
    @EnumSource(value = RefreshOutcome.Reason.class, names = {"UNKNOWN", "EXPIRED", "INACTIVE_ACCOUNT"})
    void demaisRecusasViramSessaoInvalida(RefreshOutcome.Reason reason) {
        when(refreshTokenService.rotateRefreshToken("antigo"))
                .thenReturn(new RefreshOutcome.Rejected(reason));

        assertThatThrownBy(() -> authService.refresh("antigo"))
                .isInstanceOf(InvalidRefreshTokenException.class);
        verifyNoInteractions(jwtService);
    }

    @Test
    void logoutDelegaARevogacaoDaSessao() {
        authService.logout("refresh");

        verify(refreshTokenService).revokeSession("refresh");
    }

    private static LoginRequest login(String password) {
        return new LoginRequest("acme", "ana@acme.com", password);
    }
}
