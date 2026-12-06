package ar.edu.utn.frc.tup.p4.reporting.configs;

import io.micrometer.context.ContextSnapshotFactory;
import io.micrometer.observation.contextpropagation.ObservationThreadLocalAccessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.support.ContextPropagatingTaskDecorator;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

// Its own small pool and bounded queue, apart from the request threads and
// exportTaskExecutor: a slow T08 can only fill this queue. Spring initializes
// and stops it. The decorator carries only the observation of the panel
// request (so the call to T08 keeps its traceparent), never its
// SecurityContext: the seed acts as the service, not as the teacher. Its two
// threads count in the rule of spring.datasource.hikari.maximum-pool-size.
/**
 * Executor of the background seed of the current lives (T08, V51).
 */
@Configuration(proxyBeanMethods = false)
public class LivesSeedExecutorConfig {

    /** Name of the executor bean; LivesSeedQueue injects it by this name. */
    public static final String LIVES_SEED_EXECUTOR = "livesSeedTaskExecutor";

    /** Prefix of the names of the seed threads. */
    public static final String THREAD_PREFIX = "lives-seed-";

    /** Threads of the seed: two courses seeded at a time. */
    public static final int SEED_THREADS = 2;

    /** Runs waiting for a thread; one more is dropped with a log. */
    static final int SEED_QUEUE_CAPACITY = 20;

    /**
     * Declares the executor of the seed; Spring initializes it.
     *
     * @return the executor, with daemon threads
     */
    @Bean(name = LIVES_SEED_EXECUTOR)
    public ThreadPoolTaskExecutor livesSeedTaskExecutor() {
        return configure(SEED_THREADS, SEED_QUEUE_CAPACITY);
    }

    /**
     * Builds and initializes a seed executor outside Spring, for the tests.
     *
     * @param threads fixed number of threads
     * @param queueCapacity runs waiting for a thread
     * @return the initialized executor
     */
    public static ThreadPoolTaskExecutor newExecutor(int threads, int queueCapacity) {
        ThreadPoolTaskExecutor executor = configure(threads, queueCapacity);
        executor.initialize();
        return executor;
    }

    /**
     * Configures a seed executor without starting it.
     *
     * @param threads fixed number of threads
     * @param queueCapacity runs waiting for a thread
     * @return the executor, not initialized
     */
    private static ThreadPoolTaskExecutor configure(int threads, int queueCapacity) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(threads);
        executor.setMaxPoolSize(threads);
        executor.setQueueCapacity(queueCapacity);
        executor.setThreadNamePrefix(THREAD_PREFIX);
        executor.setDaemon(true);
        executor.setTaskDecorator(new ContextPropagatingTaskDecorator(ContextSnapshotFactory.builder()
                .captureKeyPredicate(ObservationThreadLocalAccessor.KEY::equals)
                .build()));
        return executor;
    }
}
