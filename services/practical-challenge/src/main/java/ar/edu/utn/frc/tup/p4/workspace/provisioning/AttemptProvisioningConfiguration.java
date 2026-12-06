package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * Pools of the attempt provisioning: a bounded executor for the jobs and a
 * scheduler of its own for the sweeper, both separate from the challenge ones.
 * Neither is a default candidate, so no other scheduled method or executor
 * injection point can pick them up by accident, and the sweeper never queues
 * behind a job on the default single-thread scheduler.
 */
@Configuration
public class AttemptProvisioningConfiguration {

    /** Bean name of the executor that runs the attempt provisioning jobs. */
    public static final String EXECUTOR = "attemptProvisioningExecutor";

    /** Bean name of the scheduler that runs the attempt sweeper. */
    public static final String SWEEPER_SCHEDULER = "attemptProvisioningScheduler";

    /** Seconds shutdown waits for a running provisioning to finish. */
    private static final int AWAIT_TERMINATION_SECONDS = 30;

    /**
     * Creates the executor. A job rejected because the queue is full is not
     * lost: its row stays PROVISIONING and the sweeper hands it over again.
     * @param properties the provisioning configuration
     * @return the bounded executor, which propagates the logging context
     */
    @Bean(value = EXECUTOR, defaultCandidate = false)
    public ThreadPoolTaskExecutor attemptProvisioningExecutor(AttemptProvisioningProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("attempt-provisioning-");
        executor.setCorePoolSize(properties.getCoreThreads());
        executor.setMaxPoolSize(properties.getMaxThreads());
        executor.setQueueCapacity(properties.getQueueCapacity());
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setTaskDecorator(ChallengeProvisioningConfiguration.mdcPropagation());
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
    public ThreadPoolTaskScheduler attemptProvisioningScheduler(AttemptProvisioningProperties properties) {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("attempt-provisioning-sweeper-");
        scheduler.setPoolSize(Math.max(1, properties.getSweeperThreads()));
        return scheduler;
    }
}
