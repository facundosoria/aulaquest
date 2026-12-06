package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * HU118: enciende el programador de tareas para el barrido de retencion de las fotos del texto. Va aparte de
 * los otros barridos porque tiene que correr aunque esos esten apagados. Repetir {@code @EnableScheduling} no
 * duplica las tareas.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.retention.integrity-snapshot-sweep.enabled", havingValue = "true")
public class IntegritySnapshotSchedulingConfig {
}
