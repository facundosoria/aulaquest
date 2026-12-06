package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** HU53: el worker funciona aunque Kafka y los demas barridos esten apagados. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.recalculation.enabled", havingValue = "true")
public class RecalculationSchedulingConfig {
}
