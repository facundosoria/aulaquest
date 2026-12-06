package ar.edu.utn.frc.tup.p4.administration.configs.llm.calibration;

import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmCalibrationClient;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.impl.DefaultLlmCalibrationClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring configuration of the LLM calibration outbound client.
 * Registers a default stub that backs off when the real M2M client to T07 is
 * active ({@code app.integration.t07.enabled=true}); the two are mutually
 * exclusive so the wiring is deterministic.
 */
@Configuration
public class LlmCalibrationClientConfig {

    /**
     * Declares the default {@link LlmCalibrationClient} bean while the real T07
     * client is disabled and no other candidate exists.
     *
     * @return the fallback implementation.
     */
    @Bean
    @ConditionalOnMissingBean(LlmCalibrationClient.class)
    @ConditionalOnProperty(name = "app.integration.t07.enabled", havingValue = "false", matchIfMissing = true)
    public LlmCalibrationClient llmCalibrationClient() {
        return new DefaultLlmCalibrationClient();
    }
}
