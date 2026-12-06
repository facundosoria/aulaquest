package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * Dedicated thread pool executor for off-thread membership revalidation and
 * confirmation checks (Task #14242, GitHub #358 point 3.3).
 *
 * <p>Not conditional on transport: runs in all profiles, so remote HTTP
 * lookups to Cursos never block message listener or request threads.</p>
 */
@Configuration
public class PurchaseMembershipCheckExecutorConfig {

    /**
     * Thread name prefix for membership check worker threads.
     */
    private static final String THREAD_NAME_PREFIX = "membership-check-";

    /**
     * Seconds shutdown waits for tasks in flight to complete.
     */
    private static final int AWAIT_TERMINATION_SECONDS = 10;

    /**
     * Builds the dedicated executor for off-thread purchase membership checks.
     * Tasks exceeding the queue capacity are rejected via
     * {@link ThreadPoolExecutor.AbortPolicy}, never run on the caller thread.
     *
     * @param poolSize core and maximum pool size
     * @param queueCapacity capacity of the work queue
     * @return the configured, initialized executor
     */
    @Bean
    public ThreadPoolTaskExecutor purchaseMembershipCheckExecutor(
            @Value("${purchase.membership-check.pool-size:2}") int poolSize,
            @Value("${purchase.membership-check.queue-capacity:100}") int queueCapacity) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix(THREAD_NAME_PREFIX);
        executor.setCorePoolSize(poolSize);
        executor.setMaxPoolSize(poolSize);
        executor.setQueueCapacity(queueCapacity);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(AWAIT_TERMINATION_SECONDS);
        executor.initialize();
        return executor;
    }
}
