package ar.edu.utn.frc.tup.p4.events;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enciende el programador de tareas solo cuando se publica a Kafka, asi local y los
 * tests no corren ningun poller.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.events.publisher.enabled", havingValue = "true")
public class EventPublishingConfig {
}
