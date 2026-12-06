package ar.edu.utn.frc.tup.p4.tutor.infrastructure;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Registers the properties of the tutor hint ladder.
 */
@Configuration
@EnableConfigurationProperties(TutorHintProperties.class)
public class TutorHintConfiguration {
}
