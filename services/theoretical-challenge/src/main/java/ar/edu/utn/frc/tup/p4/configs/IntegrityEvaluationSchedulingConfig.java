package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** ITG-03: programa integridad aunque los demas barridos y el publicador esten apagados. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.integrity.evaluation.enabled", havingValue = "true")
public class IntegrityEvaluationSchedulingConfig {
}
