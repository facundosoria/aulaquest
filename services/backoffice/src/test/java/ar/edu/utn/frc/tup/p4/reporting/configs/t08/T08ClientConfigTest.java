package ar.edu.utn.frc.tup.p4.reporting.configs.t08;

import ar.edu.utn.frc.tup.p4.common.integration.ManagedRestClientBuilders;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenConfig;
import ar.edu.utn.frc.tup.p4.configs.T01ClientConfig;
import ar.edu.utn.frc.tup.p4.reporting.configs.StudentLivesProperties;
import ar.edu.utn.frc.tup.p4.reporting.services.lives.StudentLivesLookupPort;
import ar.edu.utn.frc.tup.p4.reporting.services.lives.impl.T08LivesAvailabilityAdapter;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Binding tests of the T08 lives client: the flag decides whether the client
 * and its adapter exist, a missing service secret fails the startup naming the
 * property, and the defaults point at accounting-service.
 */
@Tag("unit")
@DisplayName("T08ClientConfig")
class T08ClientConfigTest {

    private static final String ENABLED = "reporting.t08-lives.enabled=true";
    private static final String CLIENT_ID = "app.integration.service-client.client-id=backoffice-service";
    private static final String CLIENT_SECRET = "app.integration.service-client.client-secret=test-secret";

    /** Binds the seed settings without the component scan. */
    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(StudentLivesProperties.class)
    static class SeedPropertiesConfig {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(ObjectMapper.class, ObjectMapper::new)
            .withUserConfiguration(ManagedRestClientBuilders.class, T01ClientConfig.class, ServiceTokenConfig.class,
                    T08ClientConfig.class, T08LivesAvailabilityAdapter.class, SeedPropertiesConfig.class);

    @Test
    @DisplayName("Without the flag there is no T08 client nor adapter: T08 is never called")
    void context_flagMissing_createsNoClient() {
        // GIVEN / WHEN
        runner.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(T08ClientConfig.T08_LIVES_REST_CLIENT);
            assertThat(context).doesNotHaveBean(StudentLivesLookupPort.class);
            assertThat(context.getBean(StudentLivesProperties.class).isEnabled()).isFalse();
        });
    }

    @Test
    @DisplayName("With the flag on and a provisioned service client the T08 adapter exists")
    void context_flagOnWithServiceClient_createsClientAndAdapter() {
        // GIVEN
        ApplicationContextRunner enabled = runner.withPropertyValues(ENABLED, CLIENT_ID, CLIENT_SECRET);

        // WHEN
        enabled.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            assertThat(context).hasBean(T08ClientConfig.T08_LIVES_REST_CLIENT);
            assertThat(context.getBean(StudentLivesLookupPort.class)).isInstanceOf(T08LivesAvailabilityAdapter.class);
        });
    }

    @Test
    @DisplayName("With the flag on but no service secret the startup fails naming the property")
    void context_flagOnWithoutSecret_failsStartup() {
        // GIVEN
        ApplicationContextRunner enabled = runner.withPropertyValues(ENABLED, CLIENT_ID);

        // WHEN
        enabled.run(context -> {
            // THEN
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause()
                    .hasMessageContaining("app.integration.service-client.client-id")
                    .hasMessageContaining("reporting.t08-lives.enabled");
        });
    }

    @Test
    @DisplayName("Without settings the client points at accounting-service with the account read scope")
    void properties_noSettings_useTheAccountingDefaults() {
        // GIVEN / WHEN
        runner.run(context -> {
            // THEN
            T08ClientProperties properties = context.getBean(T08ClientProperties.class);
            assertThat(properties.getBasePath()).isEqualTo("/api/accounting");
            assertThat(properties.getAudience()).isEqualTo("accounting-service");
            assertThat(properties.getLivesPath())
                    .isEqualTo("/courses/{courseId}/accounts/{studentId}/lives-availability");
            assertThat(properties.getLivesScope()).isEqualTo("accounting.account.read");
            assertThat(properties.getConnectTimeoutMs()).isEqualTo(1_000L);
            assertThat(properties.getReadTimeoutMs()).isEqualTo(1_500L);
            assertThat(properties.getMaxReadAttempts()).isEqualTo(1);
            StudentLivesProperties lives = context.getBean(StudentLivesProperties.class);
            assertThat(lives.getMaxSeedsPerRun()).isEqualTo(10);
            assertThat(lives.getReseedAfter()).isEqualTo(Duration.ofHours(6));
            assertThat(lives.getNoAccountRetryAfter()).isEqualTo(Duration.ofMinutes(10));
            assertThat(lives.getServiceFailureBackoff()).isEqualTo(Duration.ofMinutes(5));
        });
    }

    @Test
    @DisplayName("Path, scope and seed limits are read from the settings")
    void properties_customSettings_areBound() {
        // GIVEN
        ApplicationContextRunner custom = runner.withPropertyValues(
                "app.integration.t08.lives-path=/v2/{c}/{s}/lives", "app.integration.t08.lives-scope=other.scope",
                "reporting.t08-lives.max-seeds-per-run=3", "reporting.t08-lives.reseed-after=15m");

        // WHEN
        custom.run(context -> {
            // THEN
            assertThat(context.getBean(T08ClientProperties.class).getLivesPath()).isEqualTo("/v2/{c}/{s}/lives");
            assertThat(context.getBean(T08ClientProperties.class).getLivesScope()).isEqualTo("other.scope");
            assertThat(context.getBean(StudentLivesProperties.class).getMaxSeedsPerRun()).isEqualTo(3);
            assertThat(context.getBean(StudentLivesProperties.class).getReseedAfter())
                    .isEqualTo(Duration.ofMinutes(15));
        });
    }

    @Test
    @DisplayName("A seed limit below one never starts")
    void properties_zeroSeedLimit_failsStartup() {
        // GIVEN
        ApplicationContextRunner invalid = runner.withPropertyValues("reporting.t08-lives.max-seeds-per-run=0");

        // WHEN
        invalid.run(context -> {
            // THEN
            assertThat(context).hasFailed();
        });
    }
}
