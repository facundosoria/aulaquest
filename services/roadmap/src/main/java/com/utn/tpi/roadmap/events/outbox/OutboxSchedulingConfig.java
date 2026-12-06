package com.utn.tpi.roadmap.events.outbox;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Habilita la ejecución programada para el {@link OutboxPoller} cuando
 * Kafka se encuentra activo en la aplicación (T-01.12.5).
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "app.kafka", name = "enabled", havingValue = "true", matchIfMissing = true)
public class OutboxSchedulingConfig {
}
