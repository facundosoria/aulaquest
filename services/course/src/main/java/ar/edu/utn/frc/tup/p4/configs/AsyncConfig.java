package ar.edu.utn.frc.tup.p4.configs;

import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Carries the correlation ids into asynchronous work. The MDC lives in a
 * thread local, so without this the log line of a failed publication loses the
 * requestId and the traceId that RequestLogFilter put there, and the trace
 * breaks exactly where it matters.
 */
@Configuration
public class AsyncConfig {

    /** Material events queued behind the single sender before submissions wait. */
    private static final int MATERIAL_QUEUE_CAPACITY = 1000;

    /** Default wait, in milliseconds, for room in the material queue. */
    private static final long DEFAULT_MATERIAL_QUEUE_TIMEOUT_MS = 5000L;

    /** How long a producer waits for room in the material queue. */
    @Value("${app.kafka.material-queue-timeout-ms:5000}")
    private long materialQueueTimeoutMs = DEFAULT_MATERIAL_QUEUE_TIMEOUT_MS;

    /**
     * Copies the MDC of the submitting thread into the executing one.
     * @return decorator applied to the application task executor
     */
    @Bean
    public TaskDecorator mdcTaskDecorator() {
        return runnable -> {
            Map<String, String> context = MDC.getCopyOfContextMap();
            return () -> {
                if (context == null) {
                    MDC.clear();
                } else {
                    MDC.setContextMap(context);
                }
                try {
                    runnable.run();
                } finally {
                    MDC.clear();
                }
            };
        };
    }

    /**
     * Creates the executor used by parameter refreshes without blocking readiness.
     * @param decorator decorator that propagates request context
     * @return configured single-thread executor
     */
    @Bean(name = "courseParameterRefreshExecutor")
    public ThreadPoolTaskExecutor courseParameterRefreshExecutor(TaskDecorator decorator) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(1);
        executor.setThreadNamePrefix("course-parameter-refresh-");
        executor.setTaskDecorator(decorator);
        executor.initialize();
        return executor;
    }

    // A full queue blocks the submitting thread instead of running the task in
    // it: CallerRunsPolicy would let a PUBLISHED overtake a queued RETIRED.
    /**
     * Sends material events one at a time so RETIRED reaches the broker before
     * its replacement, even for the same key.
     *
     * @param decorator decorator that propagates request context
     * @return configured single-thread executor
     */
    @Bean(name = "courseMaterialExecutor")
    public ThreadPoolTaskExecutor courseMaterialExecutor(TaskDecorator decorator) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(MATERIAL_QUEUE_CAPACITY);
        executor.setThreadNamePrefix("course-material-");
        executor.setTaskDecorator(decorator);
        executor.setRejectedExecutionHandler((task, pool) -> queueOrReject(task, pool, materialQueueTimeoutMs));
        executor.initialize();
        return executor;
    }

    /**
     * Queues the task while the bounded queue has room and fails after the
     * configured wait, so a broker outage cannot block a producer forever.
     *
     * @param task material event to run
     * @param pool single-thread executor
     * @param timeoutMs how long to wait for room
     */
    static void queueOrReject(Runnable task, ThreadPoolExecutor pool, long timeoutMs) {
        if (pool.isShutdown()) {
            throw new RejectedExecutionException("The material executor is shut down");
        }
        try {
            if (!pool.getQueue().offer(task, timeoutMs, TimeUnit.MILLISECONDS)) {
                throw new RejectedExecutionException(
                        "The material event queue is full after " + timeoutMs + " ms");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new RejectedExecutionException("Interrupted while queueing a material event", interrupted);
        }
    }
}
