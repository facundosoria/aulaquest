package ar.edu.utn.frc.tup.p4.administration.configs.llm.provider;

import ar.edu.utn.frc.tup.p4.administration.services.llm.provider.LlmProviderClient;
import ar.edu.utn.frc.tup.p4.administration.services.llm.provider.impl.DefaultLlmProviderClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring configuration for the LLM provider outbound client.
 * Registers a default client stub that automatically backs off when a dedicated
 * client bean (e.g. M2M client towards T07) is provided.
 */
@Configuration
public class LlmProviderClientConfig {

    /**
     * Declares the default {@link LlmProviderClient} bean when no other
     * candidate exists and real T07 client is disabled.
     *
     * @return fallback implementation of {@link LlmProviderClient}
     */
    @Bean
    @ConditionalOnMissingBean(LlmProviderClient.class)
    @ConditionalOnProperty(name = "app.integration.t07.enabled", havingValue = "false", matchIfMissing = true)
    public LlmProviderClient llmProviderClient() {
        return new DefaultLlmProviderClient();
    }
}
