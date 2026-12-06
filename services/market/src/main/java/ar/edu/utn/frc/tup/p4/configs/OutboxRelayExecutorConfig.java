package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * Kafka-only executor of the outbox relay runs (GitHub #358 / Task #14241,
 * design KD3). One thread runs every relay run of the instance, so a scheduled
 * tick and an after-commit wake never overlap; the runner coalesces requests,
 * so at most one run waits in the queue.
 */
@Configuration
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "kafka")
public class OutboxRelayExecutorConfig {

    /**
     * Thread name prefix of the relay thread.
     */
    private static final String THREAD_NAME_PREFIX = "outbox-relay-";

    /**
     * Threads of the executor: exactly one, so relay runs never overlap.
     */
    private static final int POOL_SIZE = 1;

    /**
     * Queued runs: the coalescing runner never queues more than one.
     */
    private static final int QUEUE_CAPACITY = 1;

    /**
     * Seconds shutdown waits for a run in flight; unsent rows stay pending for
     * the next start.
     */
    private static final int AWAIT_TERMINATION_SECONDS = 10;

    /**
     * Builds the single-thread relay executor. A submit beyond the queue is
     * rejected with {@link ThreadPoolExecutor.AbortPolicy}, never run on the
     * caller's thread.
     *
     * @return the configured, started executor
     */
    @Bean
    public ThreadPoolTaskExecutor outboxRelayExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix(THREAD_NAME_PREFIX);
        executor.setCorePoolSize(POOL_SIZE);
        executor.setMaxPoolSize(POOL_SIZE);
        executor.setQueueCapacity(QUEUE_CAPACITY);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(AWAIT_TERMINATION_SECONDS);
        executor.initialize();
        return executor;
    }
}
