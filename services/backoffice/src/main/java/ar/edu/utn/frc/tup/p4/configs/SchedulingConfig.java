package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables scheduled tasks (outbox publisher, read model projection, export
 * cleanup, alert evaluation). They share spring.task.scheduling.pool.size.
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
