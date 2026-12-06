package ar.edu.utn.frc.tup.p4.composition.infrastructure;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the pure composition collaborators with the configured execution budget. */
@Configuration
@SuppressWarnings("PMD.CommentSize")
public class CompositionConfiguration {

    /**
     * Creates the scaffold planner.
     * @param properties the composition budget
     * @return the planner
     */
    @Bean
    public ComponentScaffoldPlanner componentScaffoldPlanner(CompositionProperties properties) {
        return new ComponentScaffoldPlanner(properties.limits());
    }

    /**
     * Plans the first composition of a new draft.
     * @param properties composition settings
     * @return the planner
     */
    @Bean
    public InitialCompositionPlanner initialCompositionPlanner(CompositionProperties properties) {
        return new InitialCompositionPlanner(properties.limits());
    }
}
