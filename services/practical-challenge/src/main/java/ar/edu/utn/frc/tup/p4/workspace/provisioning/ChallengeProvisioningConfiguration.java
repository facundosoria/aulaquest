package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import org.slf4j.MDC;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.util.Map;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * Pools of the challenge provisioning: a bounded executor for the jobs and a
 * scheduler of its own for the sweeper. Neither is a default candidate, so no
 * other scheduled method or executor injection point can pick them up by
 * accident, and the sweeper never queues behind a job on the default
 * single-thread scheduler.
 */
@Configuration
public class ChallengeProvisioningConfiguration {

    /** Bean name of the executor that runs the provisioning jobs. */
    public static final String EXECUTOR = "challengeProvisioningExecutor";

    /** Bean name of the scheduler that runs the sweeper. */
    public static final String SWEEPER_SCHEDULER = "challengeProvisioningScheduler";

    /** Seconds shutdown waits for a running provisioning to finish. */
    private static final int AWAIT_TERMINATION_SECONDS = 30;

    /**
     * Creates the executor. A job rejected because the queue is full is not
     * lost: its row stays PROVISIONING and the sweeper hands it over again.
     * @param properties the provisioning configuration
     * @return the bounded executor, which propagates the logging context
     */
    @Bean(value = EXECUTOR, defaultCandidate = false)
    public ThreadPoolTaskExecutor challengeProvisioningExecutor(ChallengeProvisioningProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("challenge-provisioning-");
        executor.setCorePoolSize(Math.max(1, properties.getCoreThreads()));
        executor.setMaxPoolSize(Math.max(Math.max(1, properties.getCoreThreads()), properties.getMaxThreads()));
        executor.setQueueCapacity(Math.max(0, properties.getQueueCapacity()));
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setTaskDecorator(mdcPropagation());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(AWAIT_TERMINATION_SECONDS);
        return executor;
    }

    /**
     * Creates the scheduler the sweeper runs on.
     * @param properties the provisioning configuration
     * @return a scheduler with its own pool
     */
    @Bean(value = SWEEPER_SCHEDULER, defaultCandidate = false)
    public ThreadPoolTaskScheduler challengeProvisioningScheduler(ChallengeProvisioningProperties properties) {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("challenge-provisioning-sweeper-");
        scheduler.setPoolSize(Math.max(1, properties.getSweeperThreads()));
        return scheduler;
    }

    /**
     * Copies the logging context of the thread that submits a job (request id,
     * trace identifiers) to the thread that runs it, and restores the previous
     * context afterwards.
     * @return the decorator
     */
    static TaskDecorator mdcPropagation() {
        return task -> {
            Map<String, String> context = MDC.getCopyOfContextMap();
            return () -> {
                Map<String, String> previous = MDC.getCopyOfContextMap();
                apply(context);
                try {
                    task.run();
                } finally {
                    apply(previous);
                }
            };
        };
    }

    private static void apply(Map<String, String> context) {
        if (context == null) {
            MDC.clear();
        } else {
            MDC.setContextMap(context);
        }
    }
}
