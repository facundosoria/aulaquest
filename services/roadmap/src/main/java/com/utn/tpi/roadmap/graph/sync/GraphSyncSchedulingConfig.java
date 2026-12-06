package com.utn.tpi.roadmap.graph.sync;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * Hilo de las copias inmediatas a Neo4j y planificador del respaldo (T-18.3).
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(GraphSyncProperties.class)
public class GraphSyncSchedulingConfig {

    /** Nombre del ejecutor de las copias inmediatas. */
    public static final String EXECUTOR = "graphSyncExecutor";

    /** Nombre del planificador del respaldo. */
    public static final String SCHEDULER = "graphSyncScheduler";

    /**
     * Un solo hilo con cola acotada: las copias inmediatas salen en orden y
     * nunca demoran la respuesta del editor. Si Neo4j está caído, la cola se
     * descarta y las marcas de Postgres quedan para el respaldo.
     *
     * @param properties tamaño de la cola de copias inmediatas
     * @return el ejecutor de las copias
     */
    @Bean(name = EXECUTOR)
    TaskExecutor graphSyncExecutor(GraphSyncProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(properties.executorQueueCapacity());
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setThreadNamePrefix("graph-sync-");
        executor.initialize();
        return executor;
    }

    // El planificador por defecto de Spring tiene un solo hilo y lo usa el
    // outbox: con Neo4j lento, una pasada del respaldo atrasaría los eventos
    // de Kafka. Este tiene su hilo propio. No es candidato por defecto para
    // que no reemplace al de Spring: solo lo usa quien lo pide por nombre.
    /**
     * Planificador propio del respaldo, aparte del que usa el outbox.
     *
     * @return el planificador, con un hilo
     */
    @Bean(name = SCHEDULER, defaultCandidate = false)
    TaskScheduler graphSyncScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("graph-sync-retry-");
        return scheduler;
    }

    /**
     * Habilita la ejecución programada del respaldo y de la reconciliación.
     */
    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    static class Scheduling {
    }
}
