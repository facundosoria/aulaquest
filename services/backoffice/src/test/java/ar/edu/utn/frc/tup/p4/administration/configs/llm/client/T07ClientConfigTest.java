package ar.edu.utn.frc.tup.p4.administration.configs.llm.client;

import ar.edu.utn.frc.tup.p4.administration.configs.llm.model.LlmAdminClientConfig;
import ar.edu.utn.frc.tup.p4.administration.services.llm.model.LlmAdminClient;
import ar.edu.utn.frc.tup.p4.administration.services.llm.model.impl.DefaultLlmAdminClient;
import ar.edu.utn.frc.tup.p4.common.integration.ManagedRestClientBuilders;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenConfig;
import ar.edu.utn.frc.tup.p4.configs.T01ClientConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Binding tests of the T07 client configuration (04-T1): the flag chooses the stub or
 * the real client, and a missing service client fails the startup naming the property.
 */
@Tag("unit")
public class T07ClientConfigTest {

    private static final String ENABLED = "app.integration.t07.enabled=true";
    private static final String CLIENT_SECRET = "app.integration.service-client.client-secret=test-secret";
    private static final String CLIENT_ID = "app.integration.service-client.client-id=backoffice-service";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(ObjectMapper.class, ObjectMapper::new)
            .withUserConfiguration(ManagedRestClientBuilders.class, T01ClientConfig.class, ServiceTokenConfig.class,
                    T07ClientConfig.class, LlmAdminClientConfig.class);

    @Test
    @DisplayName("Without the flag there is no T07 RestClient and the stub answers")
    void context_flagMissing_keepsStubAndNoT07Client() {
        // GIVEN / WHEN
        runner.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(T07ClientConfig.T07_REST_CLIENT);
            assertThat(context).hasSingleBean(ServiceTokenProvider.class);
            assertThat(context.getBean(LlmAdminClient.class)).isInstanceOf(DefaultLlmAdminClient.class);
        });
    }

    @Test
    @DisplayName("With the flag and a provisioned service client the T07 RestClient exists")
    void context_flagOnWithServiceClient_createsT07Client() {
        // GIVEN
        ApplicationContextRunner enabled = runner.withPropertyValues(ENABLED, CLIENT_ID, CLIENT_SECRET);

        // WHEN
        enabled.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            assertThat(context).hasBean(T07ClientConfig.T07_REST_CLIENT);
        });
    }

    @Test
    @DisplayName("With the flag but no secret the startup fails naming the property")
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
    @DisplayName("Zero read attempts fails the startup")
    void context_zeroReadAttempts_failsStartup() {
        // GIVEN
        ApplicationContextRunner invalid = runner.withPropertyValues("app.integration.t07.max-read-attempts=0");

        // WHEN
        invalid.run(context -> {
            // THEN
            assertThat(context).hasFailed();
        });
    }
}
