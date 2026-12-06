package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * HU82: enciende el programador de tareas para el barrido de correcciones vencidas. Va aparte de
 * {@code EventPublishingConfig} porque el barrido tiene que correr aunque no se publique a Kafka:
 * sin broker alcanzable, es lo unico que pone al dia las correcciones vencidas.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.correction.manual-deadline.sweep-enabled", havingValue = "true")
public class CorrectionExpirationConfig {
}
