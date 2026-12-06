package ar.edu.utn.frc.tup.p4.services;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Pool and scheduler of the course import creation workers. A separate pool keeps a long import
 * from consuming HTTP threads or the outbox scheduler.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@SuppressWarnings("PMD.CommentSize")
@EnableConfigurationProperties(CourseImportJobProperties.class)
public class CourseImportJobSchedulingConfig {

    /** Name of the creation executor. */
    public static final String EXECUTOR = "courseImportExecutor";

    /** Queue room per worker, in batches. */
    private static final int QUEUE_BATCHES = 4;

    /**
     * Bounded pool of creation workers.
     *
     * @param properties workers and batch size
     * @return the executor
     */
    @Bean(name = EXECUTOR)
    TaskExecutor courseImportExecutor(CourseImportJobProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(properties.workers());
        executor.setMaxPoolSize(properties.workers());
        executor.setQueueCapacity(Math.max(1, properties.batchSize()) * QUEUE_BATCHES);
        executor.setThreadNamePrefix("course-import-");
        executor.initialize();
        return executor;
    }
}
