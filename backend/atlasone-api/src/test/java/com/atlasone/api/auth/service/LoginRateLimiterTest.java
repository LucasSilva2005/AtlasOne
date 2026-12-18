package com.atlasone.api.auth.service;

import com.atlasone.api.auth.exception.LoginRateLimitedException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginRateLimiterTest {

    private static final Duration WINDOW = Duration.ofMinutes(15);
    private static final String IP = "203.0.113.10";

    private MutableClock clock;
    private LoginRateLimiter limiter;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-12-17T12:00:00Z"));
        limiter = new LoginRateLimiter(5, 20, WINDOW, 10_000, clock);
    }

    @Test
    void contaEhBloqueadaNaQuintaFalha() {
        failTimes(IP, "acme", "ana@acme.com", 4);
        assertThatCode(() -> limiter.checkAllowed(IP, "acme", "ana@acme.com")).doesNotThrowAnyException();

        failTimes(IP, "acme", "ana@acme.com", 1);

        assertThatThrownBy(() -> limiter.checkAllowed(IP, "acme", "ana@acme.com"))
                .isInstanceOf(LoginRateLimitedException.class)
                .satisfies(error -> assertThat(((LoginRateLimitedException) error).getRetryAfterSeconds())
                        .isEqualTo(WINDOW.toSeconds()));
    }

    @Test
    void bloqueioDaContaValeDeQualquerIp() {
        failTimes(IP, "acme", "ana@acme.com", 5);

        assertThatThrownBy(() -> limiter.checkAllowed("198.51.100.7", "acme", "ana@acme.com"))
                .isInstanceOf(LoginRateLimitedException.class);
    }

    @Test
    void outraContaNoMesmoIpContinuaLiberadaAteOLimiteDoIp() {
        failTimes(IP, "acme", "ana@acme.com", 5);

        assertThatCode(() -> limiter.checkAllowed(IP, "acme", "bia@acme.com")).doesNotThrowAnyException();
    }

    @Test
    void ipEhBloqueadoAoSomarFalhasEmContasDiferentes() {
        for (int i = 0; i < 20; i++) {
            limiter.recordFailure(IP, "acme", "user" + i + "@acme.com");
        }

        assertThatThrownBy(() -> limiter.checkAllowed(IP, "acme", "nova@acme.com"))
                .isInstanceOf(LoginRateLimitedException.class);
        assertThatCode(() -> limiter.checkAllowed("198.51.100.7", "acme", "nova@acme.com"))
                .doesNotThrowAnyException();
    }

    @Test
    void bloqueioTerminaAoFimDaJanela() {
        failTimes(IP, "acme", "ana@acme.com", 5);

        clock.advance(WINDOW.minusMinutes(5));
        assertThatThrownBy(() -> limiter.checkAllowed(IP, "acme", "ana@acme.com"))
                .isInstanceOf(LoginRateLimitedException.class)
                .satisfies(error -> assertThat(((LoginRateLimitedException) error).getRetryAfterSeconds())
                        .isEqualTo(Duration.ofMinutes(5).toSeconds()));

        clock.advance(Duration.ofMinutes(5));
        assertThatCode(() -> limiter.checkAllowed(IP, "acme", "ana@acme.com")).doesNotThrowAnyException();
    }

    @Test
    void falhaDepoisDaJanelaComecaNovaContagem() {
        failTimes(IP, "acme", "ana@acme.com", 4);
        clock.advance(WINDOW);
        failTimes(IP, "acme", "ana@acme.com", 4);

        assertThatCode(() -> limiter.checkAllowed(IP, "acme", "ana@acme.com")).doesNotThrowAnyException();
    }

    @Test
    void loginComSucessoZeraAContaMasNaoOIp() {
        LoginRateLimiter strictIp = new LoginRateLimiter(5, 6, WINDOW, 10_000, clock);

        for (int i = 0; i < 4; i++) {
            strictIp.recordFailure(IP, "acme", "ana@acme.com");
        }
        strictIp.recordSuccess("acme", "ana@acme.com");
        for (int i = 0; i < 2; i++) {
            strictIp.recordFailure(IP, "acme", "ana@acme.com");
        }

        // Conta: 2 falhas desde o sucesso (liberada). IP: 6 falhas no total (bloqueado).
        assertThatThrownBy(() -> strictIp.checkAllowed(IP, "acme", "ana@acme.com"))
                .isInstanceOf(LoginRateLimitedException.class);
        assertThatCode(() -> strictIp.checkAllowed("198.51.100.7", "acme", "ana@acme.com"))
                .doesNotThrowAnyException();
    }

    @Test
    void numeroDeChavesEmMemoriaEhLimitado() {
        LoginRateLimiter small = new LoginRateLimiter(5, 20, WINDOW, 4, clock);

        for (int i = 0; i < 50; i++) {
            small.recordFailure("10.0.0." + i, "acme", "user" + i + "@acme.com");
            clock.advance(Duration.ofSeconds(1));
        }

        assertThat(small.trackedKeys()).isLessThanOrEqualTo(4);
    }

    @Test
    void emailNaoFicaGuardadoEmTextoNaMemoria() {
        limiter.recordFailure(IP, "acme", "ana@acme.com");

        @SuppressWarnings("unchecked")
        Map<String, ?> counters = (Map<String, ?>) ReflectionTestUtils.getField(limiter, "counters");

        assertThat(counters.keySet()).noneMatch(key -> key.contains("ana@acme.com") || key.contains("acme\n"));
    }

    private void failTimes(String ip, String organization, String email, int times) {
        for (int i = 0; i < times; i++) {
            limiter.recordFailure(ip, organization, email);
        }
    }
}
