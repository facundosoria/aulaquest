package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/** P8: el provider que falla cerrado solo existe con la URL del token vacia, nunca con una URL real. */
class ServiceTokenFallbackConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ServiceTokenFallbackConfig.class);

    @Test
    @DisplayName("P8: con la URL del token vacia se registra el provider que falla cerrado")
    void anEmptyUrlRegistersTheFailClosedProvider() {
        runner.withPropertyValues("authz.service-token.url=")
                .run(context -> assertThat(context).hasSingleBean(ServiceTokenProvider.class));
    }

    @Test
    @DisplayName("P8: sin la propiedad tambien se registra el provider que falla cerrado")
    void aMissingUrlRegistersTheFailClosedProvider() {
        runner.run(context -> assertThat(context).hasSingleBean(ServiceTokenProvider.class));
    }

    @Test
    @DisplayName("P8: con una URL real no se registra y no tapa al provider del starter")
    void aRealUrlDoesNotShadowTheStarterProvider() {
        runner.withPropertyValues("authz.service-token.url=http://gateway/api/users/public/auth/token")
                .run(context -> assertThat(context).doesNotHaveBean(ServiceTokenProvider.class));
    }
}
