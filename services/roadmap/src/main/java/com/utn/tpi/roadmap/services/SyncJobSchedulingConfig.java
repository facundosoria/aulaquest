package com.utn.tpi.roadmap.services;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Pool y planificador de los workers de sincronización (T-37.2). Es un pool
 * propio para que un sync lento no consuma hilos HTTP ni el executor del outbox.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableConfigurationProperties(SyncJobProperties.class)
public class SyncJobSchedulingConfig {

    /** Nombre del ejecutor de sincronizaciones. */
    public static final String EXECUTOR = "syncJobExecutor";

    /** Lugar en la cola por worker, en lotes. */
    private static final int QUEUE_BATCHES = 4;

    /**
     * Pool acotado de workers.
     *
     * @param properties cantidad de workers y tamaño de lote
     * @return el ejecutor
     */
    @Bean(name = EXECUTOR)
    TaskExecutor syncJobExecutor(SyncJobProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(properties.workers());
        executor.setMaxPoolSize(properties.workers());
        executor.setQueueCapacity(Math.max(1, properties.batchSize()) * QUEUE_BATCHES);
        executor.setThreadNamePrefix("roadmap-sync-");
        executor.initialize();
        return executor;
    }
}
