package ar.edu.utn.frc.tup.p4.administration.configs.llm.model;

import ar.edu.utn.frc.tup.p4.administration.services.llm.model.LlmAdminClient;
import ar.edu.utn.frc.tup.p4.administration.services.llm.model.impl.DefaultLlmAdminClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring configuration of the LLM admin outbound client.
 * Registers a default stub that backs off when the real M2M client to T07 is
 * active ({@code app.integration.t07.enabled=true}); the two are mutually
 * exclusive so the wiring is deterministic.
 */
@Configuration
public class LlmAdminClientConfig {

    /**
     * Declares the default {@link LlmAdminClient} bean while the real T07
     * client is disabled and no other candidate exists.
     *
     * @return the fallback implementation.
     */
    @Bean
    @ConditionalOnMissingBean(LlmAdminClient.class)
    @ConditionalOnProperty(name = "app.integration.t07.enabled", havingValue = "false", matchIfMissing = true)
    public LlmAdminClient llmAdminClient() {
        return new DefaultLlmAdminClient();
    }
}
