package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import ar.edu.utn.frc.tup.p4.composition.infrastructure.CompositionProperties;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the planner of the detected composition with the execution budget of the composition module.
 */
@Configuration
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public class DetectedCompositionConfiguration {

    /**
     * Creates the planner.
     * @param properties the composition budget
     * @return the planner
     */
    @Bean
    public DetectedCompositionPlanner detectedCompositionPlanner(CompositionProperties properties) {
        return new DetectedCompositionPlanner(properties.limits());
    }
}
