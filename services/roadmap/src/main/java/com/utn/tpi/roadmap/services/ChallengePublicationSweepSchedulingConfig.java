package com.utn.tpi.roadmap.services;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * Planificador propio del barrido de publicación. Cada pasada consulta al Motor y no debe
 * atrasar la publicación de eventos del outbox ni el recálculo de disponibilidad.
 */
@Configuration(proxyBeanMethods = false)
@SuppressWarnings("PMD.CommentSize")
public class ChallengePublicationSweepSchedulingConfig {

    /** Nombre del planificador usado por {@link ChallengePublicationSweep}. */
    public static final String SCHEDULER = "challengePublicationSweepTaskScheduler";

    /**
     * Planificador de un solo hilo, sin reemplazar al planificador por defecto.
     *
     * @return el planificador del barrido
     */
    @Bean(name = SCHEDULER, defaultCandidate = false)
    TaskScheduler challengePublicationSweepTaskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("challenge-publication-sweep-");
        return scheduler;
    }
}
