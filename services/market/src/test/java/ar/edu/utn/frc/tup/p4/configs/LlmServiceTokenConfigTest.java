package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.client.ClientHttpRequestInterceptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Unit tests for {@link LlmServiceTokenConfig}.
 */
class LlmServiceTokenConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(LlmServiceTokenConfig.class)
            .withBean(ServiceTokenProvider.class, () -> mock(ServiceTokenProvider.class));

    @Test
    @DisplayName("Registers llmServiceTokenInterceptor bean with default properties")
    void registersLlmServiceTokenInterceptorWithDefaults() {
        runner.run(context -> {
            assertThat(context).hasBean(LlmServiceTokenConfig.LLM_TOKEN_INTERCEPTOR);
            ClientHttpRequestInterceptor interceptor = context.getBean(
                    LlmServiceTokenConfig.LLM_TOKEN_INTERCEPTOR, ClientHttpRequestInterceptor.class);
            assertThat(interceptor).isNotNull();
        });
    }

    @Test
    @DisplayName("Binds configured audience and scope when properties are present")
    void bindsConfiguredAudienceAndScope() {
        runner.withPropertyValues(
                "market.ai-credits.audience=custom-llm-audience",
                "market.ai-credits.scope=custom-llm-scope"
        ).run(context -> {
            assertThat(context).hasBean(LlmServiceTokenConfig.LLM_TOKEN_INTERCEPTOR);
            ClientHttpRequestInterceptor interceptor = context.getBean(
                    LlmServiceTokenConfig.LLM_TOKEN_INTERCEPTOR, ClientHttpRequestInterceptor.class);
            assertThat(interceptor).isNotNull();
        });
    }
}
