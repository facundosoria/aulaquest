package ar.edu.utn.frc.tup.p4.administration.configs.llm.calibration;

import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.LlmCalibrationClient;
import ar.edu.utn.frc.tup.p4.administration.services.llm.calibration.impl.DefaultLlmCalibrationClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.test.context.TestConfiguration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests of {@link LlmCalibrationClientConfig}: the fallback client is registered
 * only while no other {@link LlmCalibrationClient} exists.
 */
@Tag("unit")
@DisplayName("LlmCalibrationClientConfig")
class LlmCalibrationClientConfigTest {

    /** Stands in for the real M2M client to T07. */
    @TestConfiguration
    static class RealClientConfig {

        @Bean
        LlmCalibrationClient realLlmCalibrationClient() {
            return Mockito.mock(LlmCalibrationClient.class);
        }
    }

    @Test
    @DisplayName("the factory method builds the fallback client")
    void llmCalibrationClient_factoryMethod_returnsDefaultClient() {
        // GIVEN
        LlmCalibrationClientConfig config = new LlmCalibrationClientConfig();

        // WHEN
        LlmCalibrationClient client = config.llmCalibrationClient();

        // THEN
        assertThat(client).isInstanceOf(DefaultLlmCalibrationClient.class);
    }

    @Test
    @DisplayName("the fallback client is registered when no other client exists")
    void llmCalibrationClient_noOtherClient_registersDefaultClient() {
        // GIVEN no real client is configured
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withUserConfiguration(LlmCalibrationClientConfig.class);

        // WHEN the context is started
        // THEN the fallback is the single client
        runner.run(context -> {
            assertThat(context).hasSingleBean(LlmCalibrationClient.class);
            assertThat(context.getBean(LlmCalibrationClient.class)).isInstanceOf(DefaultLlmCalibrationClient.class);
        });
    }

    @Test
    @DisplayName("the fallback client backs off when the real client is enabled")
    void llmCalibrationClient_realClientEnabled_backsOff() {
        // GIVEN the T07 client is enabled and a real client bean exists
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withPropertyValues("app.integration.t07.enabled=true")
                .withUserConfiguration(RealClientConfig.class, LlmCalibrationClientConfig.class);

        // WHEN the context is started
        // THEN only the real client is present
        runner.run(context -> {
            assertThat(context).hasSingleBean(LlmCalibrationClient.class);
            assertThat(context).doesNotHaveBean(DefaultLlmCalibrationClient.class);
        });
    }
}
