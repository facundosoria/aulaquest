package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Wiring of the deadline freeze job: registers its settings.
 */
@Configuration
@EnableConfigurationProperties(DeadlineFreezeProperties.class)
public class DeadlineFreezeConfiguration {
}
