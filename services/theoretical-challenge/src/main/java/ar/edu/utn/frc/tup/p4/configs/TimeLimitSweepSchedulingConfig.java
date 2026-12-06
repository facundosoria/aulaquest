package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * HU102: enciende el programador de tareas para el barrido de intentos SUBMIT vencidos. Va aparte
 * de {@code EventPublishingConfig} y de {@code CorrectionExpirationConfig} porque el barrido tiene
 * que correr aunque esos dos esten apagados: es el respaldo cuando el {@code ATTEMPT_EXPIRED} no
 * llega. Repetir {@code @EnableScheduling} no duplica las tareas.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.attempts.time-limit-sweep.enabled", havingValue = "true")
public class TimeLimitSweepSchedulingConfig {
}
