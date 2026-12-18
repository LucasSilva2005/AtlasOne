package com.atlasone.api.auth.service;

import com.atlasone.api.auth.dto.LoginRequest;
import com.atlasone.api.auth.dto.LoginResponse;
import com.atlasone.api.auth.exception.InvalidRefreshTokenException;
import com.atlasone.api.auth.exception.RefreshTokenReuseException;
import com.atlasone.api.common.security.JwtService;
import com.atlasone.api.organization.entity.Organization;
import com.atlasone.api.organization.repository.OrganizationRepository;
import com.atlasone.api.user.entity.AppUser;
import com.atlasone.api.user.repository.AppUserRepository;

import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Optional;

@Service
public class AuthService {

        private static final String ACTIVE_STATUS = "active";
        private static final String INVALID_CREDENTIALS = "Credenciais inválidas.";
        private static final long ACCESS_TOKEN_SECONDS = 900;

        private final OrganizationRepository organizationRepository;
        private final AppUserRepository appUserRepository;
        private final PasswordEncoder passwordEncoder;
        private final JwtService jwtService;
        private final RefreshTokenService refreshTokenService;
        private final LoginRateLimiter loginRateLimiter;

        /**
         * Hash usado quando a organização ou o usuário não existem, para que o login
         * gaste o mesmo tempo de BCrypt e não revele quais e-mails estão cadastrados.
         */
        private final String dummyPasswordHash;

        public AuthService(
                        OrganizationRepository organizationRepository,
                        AppUserRepository appUserRepository,
                        PasswordEncoder passwordEncoder,
                        JwtService jwtService,
                        RefreshTokenService refreshTokenService,
                        LoginRateLimiter loginRateLimiter) {
                this.organizationRepository = organizationRepository;
                this.appUserRepository = appUserRepository;
                this.passwordEncoder = passwordEncoder;
                this.jwtService = jwtService;
                this.refreshTokenService = refreshTokenService;
                this.loginRateLimiter = loginRateLimiter;
                this.dummyPasswordHash = passwordEncoder.encode(
                                "atlasone-dummy-password-for-constant-time-login");
        }

        public LoginResponse login(LoginRequest request, String clientIp) {

                String organizationSlug = request.organizationSlug()
                                .trim()
                                .toLowerCase(Locale.ROOT);

                String email = request.email()
                                .trim()
                                .toLowerCase(Locale.ROOT);

                loginRateLimiter.checkAllowed(clientIp, organizationSlug, email);

                Optional<AppUser> user = organizationRepository
                                .findBySlugAndStatus(organizationSlug, ACTIVE_STATUS)
                                .map(Organization::getId)
                                .flatMap(organizationId -> appUserRepository
                                                .findByOrganizationIdAndEmailAndStatus(
                                                                organizationId,
                                                                email,
                                                                ACTIVE_STATUS));

                String passwordHash = user
                                .map(AppUser::getPasswordHash)
                                .orElse(dummyPasswordHash);

                boolean passwordMatches = passwordEncoder.matches(request.password(), passwordHash);

                if (user.isEmpty() || !passwordMatches) {
                        loginRateLimiter.recordFailure(clientIp, organizationSlug, email);
                        throw new BadCredentialsException(INVALID_CREDENTIALS);
                }

                loginRateLimiter.recordSuccess(organizationSlug, email);

                return new LoginResponse(
                                jwtService.generateAccessToken(user.get()),
                                refreshTokenService.createRefreshToken(user.get()),
                                "Bearer",
                                ACCESS_TOKEN_SECONDS);
        }

        /**
         * A renovação roda inteira numa transação do RefreshTokenService, que termina com
         * commit mesmo quando o token é recusado. A exceção HTTP é lançada só depois, para
         * que a revogação já esteja gravada.
         */
        public LoginResponse refresh(String rawRefreshToken) {

                RefreshOutcome outcome = refreshTokenService.rotateRefreshToken(rawRefreshToken);

                if (outcome instanceof RefreshOutcome.Rotated rotated) {
                        return new LoginResponse(
                                        jwtService.generateAccessToken(rotated.user()),
                                        rotated.refreshToken(),
                                        "Bearer",
                                        ACCESS_TOKEN_SECONDS);
                }

                RefreshOutcome.Rejected rejected = (RefreshOutcome.Rejected) outcome;

                if (rejected.reason() == RefreshOutcome.Reason.REUSED) {
                        throw new RefreshTokenReuseException();
                }

                throw new InvalidRefreshTokenException();
        }

        public void logout(String rawRefreshToken) {
                refreshTokenService.revokeSession(rawRefreshToken);
        }
}
