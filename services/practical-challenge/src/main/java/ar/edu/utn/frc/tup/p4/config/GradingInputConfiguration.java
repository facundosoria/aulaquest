package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInputProperties;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Registers what a grading inference may be shown and its maximum prompt size. */
@Configuration
@EnableConfigurationProperties(GradingInputProperties.class)
public class GradingInputConfiguration {
}
