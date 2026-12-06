package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceLimitsProperties;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPlanAiRecoveryProperties;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryProperties;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRetryProperties;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Registers the recovery delays even when the scheduled tick is disabled, so the store can
 * always schedule its next action and a deployment never falls back to an implicit delay.
 */
@Configuration
@EnableConfigurationProperties({GradingRecoveryProperties.class, GradingRetryProperties.class,
        GradingInferenceLimitsProperties.class, GradingPlanAiRecoveryProperties.class})
@SuppressWarnings("PMD.CommentSize")
public class GradingRecoveryConfiguration {
}
