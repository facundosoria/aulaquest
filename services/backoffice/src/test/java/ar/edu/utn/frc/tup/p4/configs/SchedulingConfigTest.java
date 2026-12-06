package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.reporting.configs.LivesSeedExecutorConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskSchedulingAutoConfiguration;
import org.springframework.boot.autoconfigure.task.TaskSchedulingProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.annotation.MergedAnnotation;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.MethodMetadata;
import org.springframework.core.type.classreading.CachingMetadataReaderFactory;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.io.IOException;
import java.io.Reader;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Thread pool shared by the scheduled tasks (#6515) and the connection pool
 * every background thread draws from. The test resources replace the
 * production application.properties on the classpath, so the production
 * values are read from their source files, found from this class's location.
 */
@Tag("unit")
class SchedulingConfigTest {

    private static final String MAIN_CLASSES_PATTERN = "classpath*:ar/edu/utn/frc/tup/p4/**/*.class";
    private static final String POOL_SIZE = "spring.task.scheduling.pool.size";
    private static final String AWAIT_TERMINATION = "spring.task.scheduling.shutdown.await-termination";
    private static final String AWAIT_PERIOD = "spring.task.scheduling.shutdown.await-termination-period";
    private static final String CONNECTION_POOL_SIZE = "spring.datasource.hikari.maximum-pool-size";
    private static final int HTTP_CONNECTION_MARGIN = 10;

    // Without the OS environment: a SCHEDULING_POOL_SIZE exported on the
    // machine or in CI must not change what these tests read.
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(context -> context.getEnvironment().getPropertySources()
                    .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME))
            .withConfiguration(AutoConfigurations.of(TaskSchedulingAutoConfiguration.class))
            .withUserConfiguration(SchedulingConfig.class);

    @Test
    @DisplayName("Without SCHEDULING_POOL_SIZE the scheduled tasks share six threads, one per task")
    void taskScheduler_variableMissing_runsSixThreads() throws IOException {
        // GIVEN
        ApplicationContextRunner production = runner.withPropertyValues(schedulingProperties());

        // WHEN
        production.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            ThreadPoolTaskScheduler scheduler = context.getBean(ThreadPoolTaskScheduler.class);
            assertThat(scheduler.getScheduledThreadPoolExecutor().getCorePoolSize()).isEqualTo(6);
        });
    }

    @Test
    @DisplayName("SCHEDULING_POOL_SIZE sets the number of scheduler threads")
    void taskScheduler_variableSet_usesItsValue() throws IOException {
        // GIVEN
        ApplicationContextRunner configured = runner.withPropertyValues(schedulingProperties())
                .withPropertyValues("SCHEDULING_POOL_SIZE=2");

        // WHEN
        configured.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            ThreadPoolTaskScheduler scheduler = context.getBean(ThreadPoolTaskScheduler.class);
            assertThat(scheduler.getScheduledThreadPoolExecutor().getCorePoolSize()).isEqualTo(2);
        });
    }

    @Test
    @DisplayName("On shutdown the scheduler waits up to 30 seconds for a running task to end")
    void taskScheduler_shutdown_waitsForRunningTasks() throws IOException {
        // GIVEN
        ApplicationContextRunner production = runner.withPropertyValues(schedulingProperties());

        // WHEN
        production.run(context -> {
            // THEN
            assertThat(context).hasNotFailed();
            TaskSchedulingProperties.Shutdown shutdown = context.getBean(TaskSchedulingProperties.class).getShutdown();
            assertThat(shutdown.isAwaitTermination()).isTrue();
            assertThat(shutdown.getAwaitTerminationPeriod()).isEqualTo(Duration.ofSeconds(30));
        });
    }

    @Test
    @DisplayName("The scheduler has a thread for every scheduled task of the code")
    void taskScheduler_productionDefault_coversEveryScheduledTask() throws IOException {
        // GIVEN
        int schedulerThreads = defaultOf(property(basePropertiesFile(), POOL_SIZE));

        // WHEN
        int scheduledTasks = backgroundUsers().scheduledTasks();

        // THEN
        assertThat(schedulerThreads).isGreaterThanOrEqualTo(scheduledTasks);
    }

    @Test
    @DisplayName("Connections: scheduled tasks + export and lives seed workers + Kafka listeners + 10 for HTTP, same in prod")
    void connectionPool_productionDefaults_leavesTenConnectionsForRequests() throws IOException {
        // GIVEN
        String basePool = property(basePropertiesFile(), CONNECTION_POOL_SIZE);
        String prodPool = property(prodPropertiesFile(), CONNECTION_POOL_SIZE);
        BackgroundUsers background = backgroundUsers();

        // WHEN
        int needed = background.scheduledTasks() + exportWorkers() + livesSeedWorkers()
                + background.listenerThreads() + HTTP_CONNECTION_MARGIN;

        // THEN
        assertThat(prodPool).isEqualTo(basePool);
        assertThat(defaultOf(basePool)).as("connection pool for %s", background).isGreaterThanOrEqualTo(needed);
    }

    /**
     * Threads of the code that may hold a connection at the same time.
     *
     * @param scheduledTasks one per @Scheduled annotation
     * @param listenerThreads one per @KafkaListener, times its concurrency
     */
    private record BackgroundUsers(int scheduledTasks, int listenerThreads) {
    }

    // Reads the class files of src/main without loading them, so the
    // consumers behind a disabled flag count too: the worst case.
    private static BackgroundUsers backgroundUsers() throws IOException {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        MetadataReaderFactory readers = new CachingMetadataReaderFactory(resolver);
        String mainClasses = SchedulingConfig.class.getProtectionDomain().getCodeSource().getLocation().toString();
        int scheduled = 0;
        int listeners = 0;
        for (Resource resource : resolver.getResources(MAIN_CLASSES_PATTERN)) {
            if (!resource.getURL().toString().startsWith(mainClasses)) {
                continue;
            }
            for (MethodMetadata method : readers.getMetadataReader(resource).getAnnotationMetadata()
                    .getDeclaredMethods()) {
                scheduled += (int) method.getAnnotations().stream(Scheduled.class).count();
                listeners += method.getAnnotations().stream(KafkaListener.class)
                        .mapToInt(SchedulingConfigTest::concurrencyOf).sum();
            }
        }
        return new BackgroundUsers(scheduled, listeners);
    }

    // A listener without its own concurrency runs one consumer thread.
    private static int concurrencyOf(MergedAnnotation<KafkaListener> listener) {
        String concurrency = listener.getString("concurrency");
        return concurrency.isBlank() ? 1 : Integer.parseInt(concurrency);
    }

    private static int exportWorkers() {
        ThreadPoolTaskExecutor executor = (ThreadPoolTaskExecutor) new AsyncConfig().exportTaskExecutor();
        try {
            return executor.getMaxPoolSize();
        } finally {
            executor.shutdown();
        }
    }

    // The bean is built but not initialized: no thread is started.
    private static int livesSeedWorkers() {
        return new LivesSeedExecutorConfig().livesSeedTaskExecutor().getMaxPoolSize();
    }

    // The value a ${VARIABLE:default} placeholder takes without the variable.
    private static int defaultOf(String placeholder) {
        return Integer.parseInt(new MockEnvironment().resolvePlaceholders(placeholder));
    }

    private static String[] schedulingProperties() throws IOException {
        Path base = basePropertiesFile();
        List<String> values = new ArrayList<>();
        for (String key : List.of(POOL_SIZE, AWAIT_TERMINATION, AWAIT_PERIOD)) {
            values.add(key + "=" + property(base, key));
        }
        return values.toArray(String[]::new);
    }

    private static Path basePropertiesFile() {
        return resourcesDir().resolve("application.properties");
    }

    private static Path prodPropertiesFile() {
        return resourcesDir().resolve("application-prod.properties");
    }

    // target/test-classes -> module directory -> src/main/resources, so the
    // test does not depend on the working directory of Maven or the IDE.
    private static Path resourcesDir() {
        try {
            Path testClasses = Path.of(SchedulingConfigTest.class.getProtectionDomain().getCodeSource()
                    .getLocation().toURI());
            return testClasses.getParent().getParent().resolve(Path.of("src", "main", "resources"));
        } catch (URISyntaxException e) {
            throw new IllegalStateException("Cannot locate the module of the test classes", e);
        }
    }

    private static String property(Path file, String key) throws IOException {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        String value = properties.getProperty(key);
        assertThat(value).as("%s in %s", key, file).isNotNull();
        return value;
    }
}
