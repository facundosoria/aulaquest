package ar.edu.utn.frc.tup.p4.community.integration.users;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.authz.HttpServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;

/** Proves the real {@code application.properties} keys reach the starter's service-token provider. */
class AuthzServiceTokenWiringTest {

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            // The starter refuses to build the provider without a MeterRegistry.
            .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
            .withConfiguration(AutoConfigurations.of(AuthzAutoConfiguration.class));

    @Test
    @DisplayName("With APP_CLIENT_SECRET set, the starter exposes the HTTP service-token provider")
    void clientSecretWiresTheHttpServiceTokenProvider() {
        runner.withPropertyValues("app.client-secret=wiring-test-secret").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(ServiceTokenProvider.class)).isInstanceOf(HttpServiceTokenProvider.class);
        });
    }

    @Test
    @DisplayName("Without APP_CLIENT_SECRET the application context fails at startup")
    void blankClientSecretFailsStartup() {
        runner.withPropertyValues("app.client-secret=").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("client credentials are required");
        });
    }
}
