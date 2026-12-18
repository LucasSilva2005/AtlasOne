package com.atlasone.api.auth.service;

import com.atlasone.api.auth.exception.LoginRateLimitedException;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Limita falhas de login por IP e por organização + e-mail, em memória.
 *
 * Cada chave acumula falhas numa janela fixa. Ao atingir o limite, a chave fica bloqueada
 * até o fim da janela e o login responde 429 sem verificar a senha. Um login bem-sucedido
 * zera a chave da conta (a do IP não, para não ajudar ataques espalhados por várias contas).
 *
 * As chaves de conta são guardadas como hash SHA-256, sem o e-mail em texto. O número de
 * chaves é limitado: ao atingir a capacidade, as expiradas são removidas e, se ainda
 * faltar espaço, as janelas mais antigas.
 *
 * Limitações conhecidas: o estado não é compartilhado entre instâncias e é perdido no
 * restart. O IP é o endereço da conexão (request.getRemoteAddr()); atrás de um proxy,
 * só configure server.forward-headers-strategy se o proxy for confiável.
 */
@Component
public class LoginRateLimiter {

    static final int MAX_FAILURES_PER_ACCOUNT = 5;
    static final int MAX_FAILURES_PER_IP = 20;
    static final Duration WINDOW = Duration.ofMinutes(15);
    static final int MAX_TRACKED_KEYS = 10_000;

    private final int maxFailuresPerAccount;
    private final int maxFailuresPerIp;
    private final Duration window;
    private final int maxTrackedKeys;
    private final Clock clock;

    private final Map<String, Counter> counters = new ConcurrentHashMap<>();

    @Autowired
    public LoginRateLimiter() {
        this(MAX_FAILURES_PER_ACCOUNT, MAX_FAILURES_PER_IP, WINDOW, MAX_TRACKED_KEYS, Clock.systemUTC());
    }

    LoginRateLimiter(
            int maxFailuresPerAccount,
            int maxFailuresPerIp,
            Duration window,
            int maxTrackedKeys,
            Clock clock
    ) {
        this.maxFailuresPerAccount = maxFailuresPerAccount;
        this.maxFailuresPerIp = maxFailuresPerIp;
        this.window = window;
        this.maxTrackedKeys = maxTrackedKeys;
        this.clock = clock;
    }

    /** Lança LoginRateLimitedException se o IP ou a conta estiverem bloqueados. */
    public void checkAllowed(String clientIp, String organizationSlug, String email) {
        Instant now = clock.instant();

        long retryAfter = Math.max(
                secondsBlocked(ipKey(clientIp), maxFailuresPerIp, now),
                secondsBlocked(accountKey(organizationSlug, email), maxFailuresPerAccount, now));

        if (retryAfter > 0) {
            throw new LoginRateLimitedException(retryAfter);
        }
    }

    public void recordFailure(String clientIp, String organizationSlug, String email) {
        Instant now = clock.instant();
        increment(ipKey(clientIp), now);
        increment(accountKey(organizationSlug, email), now);
    }

    public void recordSuccess(String organizationSlug, String email) {
        counters.remove(accountKey(organizationSlug, email));
    }

    int trackedKeys() {
        return counters.size();
    }

    private long secondsBlocked(String key, int limit, Instant now) {
        Counter counter = counters.get(key);

        if (counter == null || counter.isExpired(now, window) || counter.failures() < limit) {
            return 0;
        }

        Instant windowEnd = counter.windowStart().plus(window);
        return Math.max(1, Duration.between(now, windowEnd).toSeconds());
    }

    private void increment(String key, Instant now) {
        if (!counters.containsKey(key) && counters.size() >= maxTrackedKeys) {
            evict(now);
        }

        counters.compute(key, (ignored, counter) ->
                counter == null || counter.isExpired(now, window)
                        ? new Counter(now, 1)
                        : new Counter(counter.windowStart(), counter.failures() + 1));
    }

    private synchronized void evict(Instant now) {
        counters.entrySet().removeIf(entry -> entry.getValue().isExpired(now, window));

        int excess = counters.size() - maxTrackedKeys + 1;

        if (excess > 0) {
            counters.entrySet().stream()
                    .sorted(Comparator.comparing(entry -> entry.getValue().windowStart()))
                    .limit(excess)
                    .map(Map.Entry::getKey)
                    .toList()
                    .forEach(counters::remove);
        }
    }

    private static String ipKey(String clientIp) {
        return "ip:" + (clientIp == null ? "unknown" : clientIp);
    }

    private static String accountKey(String organizationSlug, String email) {
        return "account:" + sha256(organizationSlug + "\n" + email);
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 indisponível.", exception);
        }
    }

    private record Counter(Instant windowStart, int failures) {

        boolean isExpired(Instant now, Duration window) {
            return !now.isBefore(windowStart.plus(window));
        }
    }
}
