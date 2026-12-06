package com.utn.tpi.roadmap.parameters;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Dispara la primera declaración del catálogo en el scheduler propio, para no
 * bloquear el arranque si Kafka todavía no responde.
 */
@Component
@ConditionalOnProperty(prefix = "app.kafka", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ParameterCatalogStartup {

    /** Publicador del catálogo. */
    private final ParameterCatalogPublisher publisher;

    /** Scheduler propio del catálogo. */
    private final TaskScheduler scheduler;

    /**
     * Crea el disparador de arranque.
     *
     * @param catalogPublisher publicador del catálogo
     * @param catalogScheduler scheduler propio del catálogo
     */
    public ParameterCatalogStartup(ParameterCatalogPublisher catalogPublisher,
                                   @Qualifier(ParameterCatalogPublisher.SCHEDULER) TaskScheduler catalogScheduler) {
        this.publisher = catalogPublisher;
        this.scheduler = catalogScheduler;
    }

    /**
     * Programa el primer intento sin bloquear {@code ApplicationReadyEvent}.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void publishOnStartup() {
        scheduler.schedule(publisher::publishNow, Instant.now());
    }
}
