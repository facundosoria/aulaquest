package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

/**
 * Enables asynchronous task execution and defines dedicated task executors.
 */
@Configuration
@EnableAsync
public class AsyncConfig {

    /** Core pool size for report export worker threads. */
    private static final int EXPORT_CORE_POOL_SIZE = 2;

    /** Maximum pool size for report export worker threads. */
    private static final int EXPORT_MAX_POOL_SIZE = 8;

    /** Queue capacity for waiting export jobs. */
    private static final int EXPORT_QUEUE_CAPACITY = 50;

    /**
     * Dedicated thread pool executor for background report exports.
     *
     * @return configured executor bean
     */
    @Bean(name = "exportTaskExecutor")
    public Executor exportTaskExecutor() {
        final ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(EXPORT_CORE_POOL_SIZE);
        executor.setMaxPoolSize(EXPORT_MAX_POOL_SIZE);
        executor.setQueueCapacity(EXPORT_QUEUE_CAPACITY);
        executor.setThreadNamePrefix("export-exec-");
        executor.initialize();
        return executor;
    }
}
