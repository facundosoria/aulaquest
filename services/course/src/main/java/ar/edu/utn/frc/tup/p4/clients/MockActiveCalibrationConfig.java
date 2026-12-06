package ar.edu.utn.frc.tup.p4.clients;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Optional;

/**
 * Test and local stand-in that reports no active calibration. It is used until
 * the gateway grants the llm.calibration.read scope to course-service.
 */
@Configuration
public class MockActiveCalibrationConfig {

    /**
     * Creates the stand-in client that always reports no calibration.
     *
     * @return client returning an empty calibration
     */
    @Bean
    @ConditionalOnProperty(name = "app.llm.active-calibration-client", havingValue = "mock")
    public ActiveCalibrationClient mockActiveCalibrationClient() {
        return (cohortId, organizationId) -> Optional.empty();
    }
}
