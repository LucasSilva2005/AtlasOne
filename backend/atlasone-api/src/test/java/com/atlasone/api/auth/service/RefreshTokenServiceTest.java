package com.atlasone.api.auth.service;

import com.atlasone.api.auth.entity.UserRefreshToken;
import com.atlasone.api.auth.repository.UserRefreshTokenRepository;
import com.atlasone.api.organization.entity.Organization;
import com.atlasone.api.organization.repository.OrganizationRepository;
import com.atlasone.api.user.entity.AppUser;
import com.atlasone.api.user.repository.AppUserRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Rotação, reuso, expiração, conta inativa e logout dos refresh tokens (sem banco).
 *
 * Além do resultado, verifica o estado final dos tokens: revogações feitas na recusa e
 * ausência de token novo quando a rotação não acontece. Que a recusa não lança exceção
 * dentro da transação (e por isso a revogação é gravada) também é verificado aqui.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RefreshTokenServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-17T12:00:00Z");
    private static final UUID ORG = UUID.randomUUID();
    private static final UUID USER = UUID.randomUUID();
    private static final UUID FAMILY = UUID.randomUUID();
    private static final String RAW_TOKEN = "token-atual";

    @Mock private UserRefreshTokenRepository tokenRepository;
    @Mock private AppUserRepository userRepository;
    @Mock private OrganizationRepository organizationRepository;

    private RefreshTokenService service;
    private AppUser user;
    private Organization organization;

    @BeforeEach
    void setUp() {
        service = new RefreshTokenService(
                tokenRepository, userRepository, organizationRepository, new MutableClock(NOW));

        user = new AppUser(ORG, "Ana", "ana@acme.com", "admin", "active", "hash", null, null);
        ReflectionTestUtils.setField(user, "id", USER);

        organization = new Organization("Acme", "acme", "active", null, null);
        ReflectionTestUtils.setField(organization, "id", ORG);

        when(organizationRepository.findById(ORG)).thenReturn(Optional.of(organization));
        when(userRepository.findByOrganizationIdAndIdAndStatus(ORG, USER, "active"))
                .thenReturn(Optional.of(user));

        when(tokenRepository.save(any(UserRefreshToken.class))).thenAnswer(invocation -> {
            UserRefreshToken saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", UUID.randomUUID());
            return saved;
        });
    }

    @Test
    void rotacaoValidaEmiteTokenNovoNaMesmaFamiliaERevogaOAtual() {
        UserRefreshToken current = storedToken(RAW_TOKEN, NOW.plus(Duration.ofDays(1)));

        RefreshOutcome outcome = service.rotateRefreshToken(RAW_TOKEN);

        assertThat(outcome).isInstanceOf(RefreshOutcome.Rotated.class);
        RefreshOutcome.Rotated rotated = (RefreshOutcome.Rotated) outcome;
        assertThat(rotated.user()).isSameAs(user);
        assertThat(rotated.refreshToken()).isNotBlank().isNotEqualTo(RAW_TOKEN);

        ArgumentCaptor<UserRefreshToken> captor = ArgumentCaptor.forClass(UserRefreshToken.class);
        verify(tokenRepository).save(captor.capture());
        UserRefreshToken issued = captor.getValue();

        assertThat(issued.getFamilyId()).isEqualTo(FAMILY);
        assertThat(issued.getOrganizationId()).isEqualTo(ORG);
        assertThat(issued.getUserId()).isEqualTo(USER);
        assertThat(issued.getTokenHash()).isEqualTo(service.hashToken(rotated.refreshToken()));
        assertThat(issued.getTokenHash()).doesNotContain(rotated.refreshToken());
        assertThat(issued.getExpiresAt()).isEqualTo(OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC).plusDays(30));
        assertThat(issued.getRevokedAt()).isNull();

        assertThat(current.getRevokedAt()).isNotNull();
        assertThat(current.getReplacedByTokenId()).isEqualTo(issued.getId());
        verify(tokenRepository, never()).revokeActiveTokensByFamilyId(any());
    }

    @Test
    void tokenJaRevogadoEhReusoERevogaAFamiliaInteiraSemEmitirTokenNovo() {
        UserRefreshToken current = storedToken(RAW_TOKEN, NOW.plus(Duration.ofDays(1)));
        current.revoke();

        RefreshOutcome outcome = service.rotateRefreshToken(RAW_TOKEN);

        assertThat(outcome).isEqualTo(new RefreshOutcome.Rejected(RefreshOutcome.Reason.REUSED));
        verify(tokenRepository).revokeActiveTokensByFamilyId(FAMILY);
        verify(tokenRepository, never()).save(any());
        verify(userRepository, never()).findByOrganizationIdAndIdAndStatus(any(), any(), anyString());
    }

    @Test
    void tokenExpiradoEhRevogadoSemEmitirTokenNovo() {
        UserRefreshToken current = storedToken(RAW_TOKEN, NOW);

        RefreshOutcome outcome = service.rotateRefreshToken(RAW_TOKEN);

        assertThat(outcome).isEqualTo(new RefreshOutcome.Rejected(RefreshOutcome.Reason.EXPIRED));
        assertThat(current.getRevokedAt()).isNotNull();
        verify(tokenRepository, never()).save(any());
        verify(tokenRepository, never()).revokeActiveTokensByFamilyId(any());
    }

    @Test
    void tokenDesconhecidoEhRecusadoSemAlterarNada() {
        when(tokenRepository.findWithLockByTokenHash(anyString())).thenReturn(Optional.empty());

        RefreshOutcome outcome = service.rotateRefreshToken("nao-existe");

        assertThat(outcome).isEqualTo(new RefreshOutcome.Rejected(RefreshOutcome.Reason.UNKNOWN));
        verify(tokenRepository, never()).save(any());
        verify(tokenRepository, never()).revokeActiveTokensByFamilyId(any());
    }

    @Test
    void usuarioInativoRevogaAFamiliaENaoEmiteTokenNovo() {
        UserRefreshToken current = storedToken(RAW_TOKEN, NOW.plus(Duration.ofDays(1)));
        when(userRepository.findByOrganizationIdAndIdAndStatus(ORG, USER, "active"))
                .thenReturn(Optional.empty());

        RefreshOutcome outcome = service.rotateRefreshToken(RAW_TOKEN);

        assertThat(outcome).isEqualTo(new RefreshOutcome.Rejected(RefreshOutcome.Reason.INACTIVE_ACCOUNT));
        verify(tokenRepository).revokeActiveTokensByFamilyId(FAMILY);
        verify(tokenRepository, never()).save(any());
        assertThat(current.getReplacedByTokenId()).isNull();
    }

    @Test
    void organizacaoInativaRevogaAFamiliaENaoEmiteTokenNovo() {
        storedToken(RAW_TOKEN, NOW.plus(Duration.ofDays(1)));
        ReflectionTestUtils.setField(organization, "status", "suspended");

        RefreshOutcome outcome = service.rotateRefreshToken(RAW_TOKEN);

        assertThat(outcome).isEqualTo(new RefreshOutcome.Rejected(RefreshOutcome.Reason.INACTIVE_ACCOUNT));
        verify(tokenRepository).revokeActiveTokensByFamilyId(FAMILY);
        verify(tokenRepository, never()).save(any());
        verify(userRepository, never()).findByOrganizationIdAndIdAndStatus(any(), any(), anyString());
    }

    @Test
    void falhaAoGravarOTokenNovoPropagaExcecaoParaDesfazerATransacao() {
        UserRefreshToken current = storedToken(RAW_TOKEN, NOW.plus(Duration.ofDays(1)));
        when(tokenRepository.save(any())).thenThrow(new IllegalStateException("banco indisponível"));

        assertThatCode(() -> service.rotateRefreshToken(RAW_TOKEN))
                .isInstanceOf(IllegalStateException.class);

        // O token atual não chega a ser marcado como substituído; com o rollback,
        // nada desta rotação fica gravado.
        assertThat(current.getReplacedByTokenId()).isNull();
    }

    @Test
    void logoutRevogaAFamiliaDoToken() {
        storedToken(RAW_TOKEN, NOW.plus(Duration.ofDays(1)));

        service.revokeSession(RAW_TOKEN);

        verify(tokenRepository).revokeActiveTokensByFamilyId(FAMILY);
    }

    @Test
    void logoutRepetidoNaoFalha() {
        storedToken(RAW_TOKEN, NOW.plus(Duration.ofDays(1)));

        service.revokeSession(RAW_TOKEN);
        service.revokeSession(RAW_TOKEN);

        verify(tokenRepository, times(2)).revokeActiveTokensByFamilyId(FAMILY);
    }

    @Test
    void logoutComTokenDesconhecidoNaoFazNadaENaoFalha() {
        when(tokenRepository.findWithLockByTokenHash(anyString())).thenReturn(Optional.empty());

        assertThatCode(() -> service.revokeSession("nao-existe")).doesNotThrowAnyException();
        verify(tokenRepository, never()).revokeActiveTokensByFamilyId(any());
    }

    @Test
    void operacoesQueRevogamRodamEmTransacao() throws NoSuchMethodException {
        assertThat(RefreshTokenService.class.getMethod("rotateRefreshToken", String.class)
                .isAnnotationPresent(Transactional.class)).isTrue();
        assertThat(RefreshTokenService.class.getMethod("revokeSession", String.class)
                .isAnnotationPresent(Transactional.class)).isTrue();
    }

    private UserRefreshToken storedToken(String rawToken, Instant expiresAt) {
        UserRefreshToken token = new UserRefreshToken(
                ORG, USER, FAMILY, service.hashToken(rawToken),
                OffsetDateTime.ofInstant(expiresAt, ZoneOffset.UTC));
        ReflectionTestUtils.setField(token, "id", UUID.randomUUID());

        when(tokenRepository.findWithLockByTokenHash(service.hashToken(rawToken)))
                .thenReturn(Optional.of(token));

        return token;
    }
}
