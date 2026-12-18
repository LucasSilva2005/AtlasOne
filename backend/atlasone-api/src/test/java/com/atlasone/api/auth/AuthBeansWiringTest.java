package com.atlasone.api.auth;

import com.atlasone.api.auth.controller.AuthController;
import com.atlasone.api.auth.repository.UserRefreshTokenRepository;
import com.atlasone.api.auth.service.AuthService;
import com.atlasone.api.auth.service.LoginRateLimiter;
import com.atlasone.api.auth.service.RefreshTokenService;
import com.atlasone.api.common.security.JwtService;
import com.atlasone.api.organization.repository.OrganizationRepository;
import com.atlasone.api.user.repository.AppUserRepository;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sobe só os beans de autenticação num contexto Spring, sem banco, com os repositórios
 * simulados. Garante que o Spring consegue instanciá-los (por exemplo, que classes com
 * mais de um construtor indicam qual usar), algo que os testes unitários, por criarem as
 * classes diretamente, não detectam.
 */
class AuthBeansWiringTest {

    @Test
    void springInstanciaOsBeansDeAutenticacao() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(UserRefreshTokenRepository.class, () -> Mockito.mock(UserRefreshTokenRepository.class));
            context.registerBean(AppUserRepository.class, () -> Mockito.mock(AppUserRepository.class));
            context.registerBean(OrganizationRepository.class, () -> Mockito.mock(OrganizationRepository.class));
            context.registerBean(PasswordEncoder.class, () -> Mockito.mock(PasswordEncoder.class));
            context.registerBean(JwtService.class, () -> Mockito.mock(JwtService.class));

            context.register(
                    LoginRateLimiter.class,
                    RefreshTokenService.class,
                    AuthService.class,
                    AuthController.class);

            context.refresh();

            assertThat(context.getBean(RefreshTokenService.class)).isNotNull();
            assertThat(context.getBean(LoginRateLimiter.class)).isNotNull();
            assertThat(context.getBean(AuthService.class)).isNotNull();
            assertThat(context.getBean(AuthController.class)).isNotNull();
        }
    }
}
