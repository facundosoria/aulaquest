package ar.edu.utn.frc.tup.p4.administration.configs.llm.provider;

import ar.edu.utn.frc.tup.p4.administration.services.llm.provider.LlmProviderClient;
import ar.edu.utn.frc.tup.p4.administration.services.llm.provider.impl.DefaultLlmProviderClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.test.context.TestConfiguration;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
@DisplayName("LlmProviderClientConfig")
class LlmProviderClientConfigTest {

    @TestConfiguration
    static class RealClientConfig {

        @Bean
        LlmProviderClient realLlmProviderClient() {
            return Mockito.mock(LlmProviderClient.class);
        }
    }

    @Test
    @DisplayName("llmProviderClient bean declaration produces DefaultLlmProviderClient instance")
    void llmProviderClient_factoryMethod_returnsDefaultInstance() {
        // GIVEN
        LlmProviderClientConfig config = new LlmProviderClientConfig();

        // WHEN
        LlmProviderClient client = config.llmProviderClient();

        // THEN
        assertThat(client).isNotNull();
        assertThat(client).isInstanceOf(DefaultLlmProviderClient.class);
    }

    @Test
    @DisplayName("the fallback client is registered when no other client exists")
    void llmProviderClient_noOtherClient_registersDefaultClient() {
        // GIVEN no real client is configured
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withUserConfiguration(LlmProviderClientConfig.class);

        // WHEN the context is started
        // THEN the fallback is the single client
        runner.run(context -> {
            assertThat(context).hasSingleBean(LlmProviderClient.class);
            assertThat(context.getBean(LlmProviderClient.class)).isInstanceOf(DefaultLlmProviderClient.class);
        });
    }

    @Test
    @DisplayName("the fallback client backs off when the real client is enabled")
    void llmProviderClient_realClientEnabled_backsOff() {
        // GIVEN the T07 client is enabled and a real client bean exists
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withPropertyValues("app.integration.t07.enabled=true")
                .withUserConfiguration(RealClientConfig.class, LlmProviderClientConfig.class);

        // WHEN the context is started
        // THEN only the real client is present
        runner.run(context -> {
            assertThat(context).hasSingleBean(LlmProviderClient.class);
            assertThat(context).doesNotHaveBean(DefaultLlmProviderClient.class);
        });
    }
}
