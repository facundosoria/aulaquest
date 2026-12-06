package com.utn.tpi.roadmap.services.chest;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * Planificador propio de los reintentos del cofre: una caída de Accounting haría esperar
 * cada crédito hasta su timeout, y eso no debe atrasar la publicación de eventos.
 */
@SuppressWarnings("PMD.CommentSize")
@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class ChestGameSchedulingConfig {

    /** Nombre del planificador usado por {@link ChestRewardRetryJob}. */
    public static final String SCHEDULER = "chestRewardTaskScheduler";

    /**
     * Planificador de un solo hilo, sin reemplazar al planificador por defecto.
     *
     * @return el planificador de los reintentos
     */
    @Bean(name = SCHEDULER, defaultCandidate = false)
    TaskScheduler chestRewardTaskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("chest-reward-");
        return scheduler;
    }
}
