package com.utn.tpi.roadmap.services;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * Planificador propio del recálculo de disponibilidad (#252). No comparte el
 * hilo por defecto con el outbox: una pasada del backfill consulta Courses por
 * cada alumno y no debe atrasar la publicación de eventos.
 */
@Configuration(proxyBeanMethods = false)
public class MandatoryAvailabilitySchedulingConfig {

    /** Nombre del planificador usado por {@link MandatoryAvailabilityScheduler}. */
    public static final String SCHEDULER = "mandatoryAvailabilityTaskScheduler";

    /**
     * Planificador de un solo hilo, sin reemplazar al planificador por defecto.
     *
     * @return el planificador del recálculo
     */
    @Bean(name = SCHEDULER, defaultCandidate = false)
    TaskScheduler mandatoryAvailabilityTaskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("mandatory-availability-");
        return scheduler;
    }
}
