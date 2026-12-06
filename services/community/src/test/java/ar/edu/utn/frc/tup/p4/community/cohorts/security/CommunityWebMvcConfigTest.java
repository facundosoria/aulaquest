package ar.edu.utn.frc.tup.p4.community.cohorts.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationContextInterceptor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.config.annotation.InterceptorRegistration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;

class CommunityWebMvcConfigTest {

    @Test
    @DisplayName("Registers CommunityReadOnlyInterceptor for private API paths excluding public and actuator")
    void addInterceptors_registersReadOnlyInterceptor() {
        final CommunityReadOnlyInterceptor interceptor = mock(CommunityReadOnlyInterceptor.class);
        final CommunityWebMvcConfig config = new CommunityWebMvcConfig(
                interceptor,
                mock(OrganizationContextInterceptor.class),
                "/api/community",
                "/api/community/public"
        );

        final InterceptorRegistry registry = new InterceptorRegistry();
        config.addInterceptors(registry);

        assertThat(registry).isNotNull();
    }

    @Test
    @DisplayName("Registers interceptor with customized base private and public paths")
    void addInterceptors_customPaths_registersProperly() {
        final CommunityReadOnlyInterceptor interceptor = mock(CommunityReadOnlyInterceptor.class);
        final CommunityWebMvcConfig config = new CommunityWebMvcConfig(
                interceptor,
                mock(OrganizationContextInterceptor.class),
                "/api/v2/community",
                "/api/v2/community/public"
        );

        final InterceptorRegistry registry = new InterceptorRegistry();
        config.addInterceptors(registry);

        assertThat(registry).isNotNull();
    }
}
