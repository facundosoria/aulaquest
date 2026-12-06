package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * Mock-only executor configuration (US-138 T07, design KD2). Provides the
 * dedicated {@code sagaLoopbackExecutor} bean the {@code mock} transport's
 * {@code LoopbackDispatcher} hands every post-commit delivery to, so it
 * never runs on the request thread. Registered only under the {@code mock}
 * transport (default): the {@code kafka} transport uses
 * {@code OutboxRelayJob} instead, and never opens this executor.
 */
@Configuration
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "mock", matchIfMissing = true)
public class LoopbackExecutorConfig {

    /**
     * Thread name prefix for the loopback executor's worker threads.
     */
    private static final String THREAD_NAME_PREFIX = "saga-loopback-";

    /**
     * Builds the mock-only saga loopback executor (KD2): core size equals
     * max size (a fixed pool), an unbounded queue, and
     * {@link ThreadPoolExecutor.AbortPolicy} — never
     * {@code CallerRunsPolicy}, which would put the work back on the
     * request thread.
     *
     * @param poolSize configured pool size (core = max), default 4
     * @return the configured, started executor
     */
    @Bean
    public ThreadPoolTaskExecutor sagaLoopbackExecutor(
            @Value("${market.messaging.loopback.pool-size:4}") int poolSize) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix(THREAD_NAME_PREFIX);
        executor.setCorePoolSize(poolSize);
        executor.setMaxPoolSize(poolSize);
        executor.setQueueCapacity(Integer.MAX_VALUE);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.initialize();
        return executor;
    }
}
