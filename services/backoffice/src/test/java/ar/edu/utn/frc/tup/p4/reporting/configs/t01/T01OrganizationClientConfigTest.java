package ar.edu.utn.frc.tup.p4.reporting.configs.t01;

import ar.edu.utn.frc.tup.p4.common.integration.ManagedRestClientBuilders;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenConfig;
import ar.edu.utn.frc.tup.p4.configs.T01ClientConfig;
import ar.edu.utn.frc.tup.p4.reporting.services.OrganizationNamePort;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.NoOpOrganizationNamePort;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.T01OrganizationNameAdapter;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Binding tests of the T01 organization name configuration: the flag chooses
 * between the no-op port and the real adapter, a missing service client fails
 * the startup naming the property, and the defaults point at users-service.
 */
@Tag("unit")
@DisplayName("T01OrganizationClientConfig")
class T01OrganizationClientConfigTest {

    private static final String ENABLED = "reporting.access.t01-organization-name-enabled=true";
    private static final String CLIENT_ID = "app.integration.service-client.client-id=backoffice-service";
    private static final String CLIENT_SECRET = "app.integration.service-client.client-secret=test-secret";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(ObjectMapper.class, ObjectMapper::new)
            .withBean(Clock.class, Clock::systemUTC)
            .withUserConfiguration(ManagedRestClientBuilders.class, T01ClientConfig.class, ServiceTokenConfig.class,
                    T01OrganizationClientConfig.class, NoOpOrganizationNamePort.class,
                    T01OrganizationNameAdapter.class);

    @Test
    @DisplayName("Without the flag there is no T01 client and the no-op port answers: no name, no call")
    void context_flagMissing_keepsTheNoOpPortAndNoClient() {
        // GIVEN / WHEN
        runner.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(T01OrganizationClientConfig.T01_ORGANIZATION_REST_CLIENT);
            assertThat(context).hasSingleBean(OrganizationNamePort.class);
            OrganizationNamePort port = context.getBean(OrganizationNamePort.class);
            assertThat(port).isInstanceOf(NoOpOrganizationNamePort.class);
            assertThat(port.displayName(UUID.randomUUID())).isEqualTo(Optional.empty());
        });
    }

    @Test
    @DisplayName("With the flag on and a provisioned service client the T01 adapter replaces the no-op port")
    void context_flagOnWithServiceClient_createsTheClientAndTheAdapter() {
        // GIVEN
        ApplicationContextRunner enabled = runner.withPropertyValues(ENABLED, CLIENT_ID, CLIENT_SECRET);

        // WHEN
        enabled.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            assertThat(context).hasBean(T01OrganizationClientConfig.T01_ORGANIZATION_REST_CLIENT);
            assertThat(context.getBean(OrganizationNamePort.class)).isInstanceOf(T01OrganizationNameAdapter.class);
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
            assertThat(context.getStartupFailure())
                    .rootCause().hasMessageContaining("app.integration.service-client.client-id");
        });
    }

    @Test
    @DisplayName("Without settings the client points at users-service with the organization scope")
    void properties_noSettings_useTheUsersServiceDefaults() {
        // GIVEN / WHEN
        runner.run(context -> {
            // THEN
            T01OrganizationClientProperties properties = context.getBean(T01OrganizationClientProperties.class);
            T01UsersClientProperties users = context.getBean(T01UsersClientProperties.class);
            assertThat(users.getBasePath()).isEqualTo("/api/users");
            assertThat(users.getAudience()).isEqualTo("users-service");
            assertThat(users.getReadTimeoutMs()).isEqualTo(3_000L);
            assertThat(users.getMaxReadAttempts()).isEqualTo(2);
            assertThat(properties.getScope()).isEqualTo("users.organizations.read");
            assertThat(properties.getOrganizationPath()).isEqualTo("/organizations/{organizationId}");
            assertThat(properties.getCacheTtl()).isEqualTo(Duration.ofMinutes(10));
            assertThat(properties.getFailureTtl()).isEqualTo(Duration.ofMinutes(1));
        });
    }

    @Test
    @DisplayName("Invalid settings never start the application")
    void properties_blankScope_failsStartup() {
        // GIVEN
        ApplicationContextRunner invalid = runner.withPropertyValues(
                "app.integration.t01-organization.scope=");

        // WHEN
        invalid.run(context -> {
            // THEN
            assertThat(context).hasFailed();
        });
    }
}
