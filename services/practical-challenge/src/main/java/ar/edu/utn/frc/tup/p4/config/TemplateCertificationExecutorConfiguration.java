package ar.edu.utn.frc.tup.p4.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * Executor of the post-commit template certification. It keeps the readback and the static validation of a
 * finalized template off the request thread, so a save answers when its version is final. Setting
 * {@code app.template-certification.async=false} runs it inline, which makes tests deterministic.
 */
@Configuration
@SuppressWarnings("PMD.CommentSize")
public class TemplateCertificationExecutorConfiguration {

    /** Threads kept alive. */
    private static final int CORE_THREADS = 2;

    /** Maximum threads. */
    private static final int MAX_THREADS = 4;

    /** Certifications queued before the caller itself runs one. */
    private static final int QUEUE_CAPACITY = 50;

    /** Seconds a worker may take to finish on shutdown. */
    private static final int SHUTDOWN_SECONDS = 20;

    /**
     * Builds the certification executor.
     * @param async whether the certification leaves the committing thread
     * @return the executor
     */
    @Bean(name = "templateCertificationExecutor")
    public Executor templateCertificationExecutor(
            @Value("${app.template-certification.async:true}") boolean async) {
        if (!async) {
            return new SyncTaskExecutor();
        }
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(CORE_THREADS);
        executor.setMaxPoolSize(MAX_THREADS);
        executor.setQueueCapacity(QUEUE_CAPACITY);
        executor.setThreadNamePrefix("template-certification-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(SHUTDOWN_SECONDS);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        return executor;
    }
}
