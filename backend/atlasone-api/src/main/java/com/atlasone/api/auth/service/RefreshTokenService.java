package com.atlasone.api.auth.service;

import com.atlasone.api.auth.entity.UserRefreshToken;
import com.atlasone.api.auth.repository.UserRefreshTokenRepository;
import com.atlasone.api.organization.repository.OrganizationRepository;
import com.atlasone.api.user.entity.AppUser;
import com.atlasone.api.user.repository.AppUserRepository;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/**
 * Ciclo de vida dos refresh tokens: emissão, rotação, detecção de reuso e logout.
 *
 * Regra transacional: os métodos públicos não lançam exceção para recusar um token.
 * Eles devolvem o resultado e deixam a transação terminar com commit, para que toda
 * revogação feita durante a recusa seja persistida. Uma exceção inesperada (falha de
 * banco, por exemplo) desfaz a transação inteira, inclusive o token novo, então nenhum
 * token fica ativo sem que a rotação tenha sido concluída.
 */
@Service
public class RefreshTokenService {

    static final String ACTIVE_STATUS = "active";

    private static final int TOKEN_BYTES = 32;
    private static final int EXPIRATION_DAYS = 30;

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRefreshTokenRepository refreshTokenRepository;
    private final AppUserRepository appUserRepository;
    private final OrganizationRepository organizationRepository;
    private final Clock clock;

    // Com dois construtores, o Spring precisa saber qual usar; o outro é só para testes.
    @Autowired
    public RefreshTokenService(
            UserRefreshTokenRepository refreshTokenRepository,
            AppUserRepository appUserRepository,
            OrganizationRepository organizationRepository
    ) {
        this(refreshTokenRepository, appUserRepository, organizationRepository, Clock.systemUTC());
    }

    RefreshTokenService(
            UserRefreshTokenRepository refreshTokenRepository,
            AppUserRepository appUserRepository,
            OrganizationRepository organizationRepository,
            Clock clock
    ) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.appUserRepository = appUserRepository;
        this.organizationRepository = organizationRepository;
        this.clock = clock;
    }

    @Transactional
    public String createRefreshToken(AppUser user) {
        return createAndSaveToken(
                user.getOrganizationId(),
                user.getId(),
                UUID.randomUUID()
        ).rawToken();
    }

    /**
     * Renova a sessão. A linha do token é bloqueada (SELECT ... FOR UPDATE), então duas
     * renovações simultâneas com o mesmo token são serializadas: a segunda encontra o
     * token já revogado e é tratada como reuso.
     *
     * Usuário e organização são verificados antes de qualquer token novo ser gravado.
     */
    @Transactional
    public RefreshOutcome rotateRefreshToken(String rawToken) {

        Optional<UserRefreshToken> found =
                refreshTokenRepository.findWithLockByTokenHash(hashToken(rawToken));

        if (found.isEmpty()) {
            return new RefreshOutcome.Rejected(RefreshOutcome.Reason.UNKNOWN);
        }

        UserRefreshToken currentToken = found.get();

        if (currentToken.getRevokedAt() != null) {
            refreshTokenRepository.revokeActiveTokensByFamilyId(currentToken.getFamilyId());
            return new RefreshOutcome.Rejected(RefreshOutcome.Reason.REUSED);
        }

        if (!currentToken.getExpiresAt().isAfter(now())) {
            currentToken.revoke();
            return new RefreshOutcome.Rejected(RefreshOutcome.Reason.EXPIRED);
        }

        Optional<AppUser> activeUser = findActiveUser(currentToken);

        if (activeUser.isEmpty()) {
            refreshTokenRepository.revokeActiveTokensByFamilyId(currentToken.getFamilyId());
            return new RefreshOutcome.Rejected(RefreshOutcome.Reason.INACTIVE_ACCOUNT);
        }

        IssuedToken newToken = createAndSaveToken(
                currentToken.getOrganizationId(),
                currentToken.getUserId(),
                currentToken.getFamilyId()
        );

        currentToken.revoke();
        currentToken.setReplacedByTokenId(newToken.id());

        return new RefreshOutcome.Rotated(activeUser.get(), newToken.rawToken());
    }

    /**
     * Encerra a sessão (família) do refresh token informado. Não informa se o token
     * existia: token desconhecido não faz nada, e repetir a chamada não muda o resultado.
     */
    @Transactional
    public void revokeSession(String rawToken) {
        refreshTokenRepository
                .findWithLockByTokenHash(hashToken(rawToken))
                .ifPresent(token ->
                        refreshTokenRepository.revokeActiveTokensByFamilyId(token.getFamilyId()));
    }

    private Optional<AppUser> findActiveUser(UserRefreshToken token) {
        boolean organizationActive = organizationRepository
                .findById(token.getOrganizationId())
                .filter(organization -> ACTIVE_STATUS.equals(organization.getStatus()))
                .isPresent();

        if (!organizationActive) {
            return Optional.empty();
        }

        return appUserRepository.findByOrganizationIdAndIdAndStatus(
                token.getOrganizationId(),
                token.getUserId(),
                ACTIVE_STATUS);
    }

    private IssuedToken createAndSaveToken(
            UUID organizationId,
            UUID userId,
            UUID familyId
    ) {
        byte[] randomBytes = new byte[TOKEN_BYTES];
        SECURE_RANDOM.nextBytes(randomBytes);

        String rawToken = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(randomBytes);

        UserRefreshToken refreshToken = new UserRefreshToken(
                organizationId,
                userId,
                familyId,
                hashToken(rawToken),
                now().plusDays(EXPIRATION_DAYS)
        );

        UserRefreshToken saved = refreshTokenRepository.save(refreshToken);

        return new IssuedToken(saved.getId(), rawToken);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }

    public String hashToken(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(
                    "Não foi possível calcular o hash do refresh token.",
                    exception
            );
        }
    }

    private record IssuedToken(UUID id, String rawToken) {
    }
}
