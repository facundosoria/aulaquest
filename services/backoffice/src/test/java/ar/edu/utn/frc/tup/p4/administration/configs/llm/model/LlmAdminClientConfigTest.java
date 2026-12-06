package ar.edu.utn.frc.tup.p4.administration.configs.llm.model;

import ar.edu.utn.frc.tup.p4.administration.services.llm.model.LlmAdminClient;
import ar.edu.utn.frc.tup.p4.administration.services.llm.model.impl.DefaultLlmAdminClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.test.context.TestConfiguration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests of {@link LlmAdminClientConfig}: the fallback client is registered only
 * while no other {@link LlmAdminClient} exists.
 */
@Tag("unit")
@DisplayName("LlmAdminClientConfig")
class LlmAdminClientConfigTest {

    /** Stands in for the future M2M client to T07. */
    @TestConfiguration
    static class RealClientConfig {

        @Bean
        LlmAdminClient realLlmAdminClient() {
            return Mockito.mock(LlmAdminClient.class);
        }
    }

    @Test
    @DisplayName("the factory method builds the fallback client")
    void llmAdminClient_factoryMethod_returnsDefaultClient() {
        // GIVEN
        LlmAdminClientConfig config = new LlmAdminClientConfig();

        // WHEN
        LlmAdminClient client = config.llmAdminClient();

        // THEN
        assertThat(client).isInstanceOf(DefaultLlmAdminClient.class);
    }

    @Test
    @DisplayName("the fallback client is registered when no other client exists")
    void llmAdminClient_noOtherClient_registersDefaultClient() {
        // GIVEN no real client is configured
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withUserConfiguration(LlmAdminClientConfig.class);

        // WHEN the context is started
        // THEN the fallback is the single client
        runner.run(context -> {
            assertThat(context).hasSingleBean(LlmAdminClient.class);
            assertThat(context.getBean(LlmAdminClient.class)).isInstanceOf(DefaultLlmAdminClient.class);
        });
    }

    @Test
    @DisplayName("the fallback client backs off when the real client is enabled")
    void llmAdminClient_realClientEnabled_backsOff() {
        // GIVEN the T07 client is enabled and a real client bean exists
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withPropertyValues("app.integration.t07.enabled=true")
                .withUserConfiguration(RealClientConfig.class, LlmAdminClientConfig.class);

        // WHEN the context is started
        // THEN only the real client is present
        runner.run(context -> {
            assertThat(context).hasSingleBean(LlmAdminClient.class);
            assertThat(context).doesNotHaveBean(DefaultLlmAdminClient.class);
        });
    }
}
