package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * Dedicated thread pool for the provisioning hop that follows a hold granted
 * synchronously ({@code market.holds.orders.transport} {@code http} or
 * {@code mock}). It keeps item provisioning, the membership revalidation and
 * the {@code confirmHold} call of lives and AI credits off the purchase
 * request thread, so the purchase {@code POST} only waits for
 * {@code createHold}.
 */
@Configuration
public class OrderProvisionExecutorConfig {

    /**
     * Name of the executor bean.
     */
    public static final String ORDER_PROVISION_EXECUTOR = "orderProvisionExecutor";

    /**
     * Thread name prefix for provisioning worker threads.
     */
    private static final String THREAD_NAME_PREFIX = "order-provision-";

    /**
     * Seconds shutdown waits for tasks in flight to complete.
     */
    private static final int AWAIT_TERMINATION_SECONDS = 10;

    /**
     * Builds the executor. Tasks over the queue capacity are rejected via
     * {@link ThreadPoolExecutor.AbortPolicy}, never run on the caller thread.
     *
     * @param poolSize core and maximum pool size
     * @param queueCapacity capacity of the work queue
     * @return the configured, initialized executor
     */
    @Bean(name = ORDER_PROVISION_EXECUTOR)
    public ThreadPoolTaskExecutor orderProvisionExecutor(
            @Value("${purchase.hold-provision.pool-size:2}") int poolSize,
            @Value("${purchase.hold-provision.queue-capacity:100}") int queueCapacity) {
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
