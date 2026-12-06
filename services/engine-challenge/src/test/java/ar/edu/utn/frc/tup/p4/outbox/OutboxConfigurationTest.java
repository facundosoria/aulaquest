package ar.edu.utn.frc.tup.p4.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import ar.edu.utn.frc.tup.p4.outbox.controller.OutboxAdminController;
import ar.edu.utn.frc.tup.p4.outbox.service.FailedOutboxEventsQuery;
import ar.edu.utn.frc.tup.p4.outbox.service.OutboxBacklogMetrics;
import ar.edu.utn.frc.tup.p4.outbox.service.OutboxPurgeService;
import ar.edu.utn.frc.tup.p4.outbox.service.OutboxPurgeSettings;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.time.Clock;
import java.util.Map;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Verifies explicit outbox wiring, conditional bean registration, and publisher/purge property defaults.
 *
 * <p>Ensures that components such as {@link OutboxPublisher} and {@link OutboxPurgeJob} only
 * instantiate when their respective configuration properties are explicitly enabled, while
 * administrative queries and services remain available by default without unintended side-effects.</p>
 */
class OutboxConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(OutboxConfiguration.class, TestDependencies.class)
            .withPropertyValues("app.api.private-path=/api/engine-challenge");

    /**
     * Verifies that omitting the publisher property keeps the background publisher disabled
     * while retaining administrative read and purge services.
     */
    @Test
    void missingPublisherPropertyKeepsPublicationDisabledAndAdminReadsAvailable() {
        runner.run(context -> assertThat(context).hasNotFailed()
                .doesNotHaveBean(OutboxPublisher.class)
                .doesNotHaveBean("outboxTaskScheduler")
                .hasSingleBean(OutboxAdminController.class)
                .hasSingleBean(FailedOutboxEventsQuery.class)
                .hasSingleBean(OutboxBacklogMetrics.class)
                .hasSingleBean(OutboxPurgeService.class)
                .hasSingleBean(OutboxPurgeSettings.class));
    }

    /**
     * Verifies that explicitly enabling the publisher property instantiates the publisher bean.
     */
    @Test
    void enablingPublisherRegistersItAlongsideTheAdminQuery() {
        runner.withPropertyValues("app.outbox.publisher-enabled=true").run(this::assertAdminAndPublisherRegistered);
    }

    /**
     * Verifies that explicitly disabling the publisher property omits both the publisher and the purge job.
     */
    @Test
    void disablingPublisherKeepsTheAdminReadAvailable() {
        runner.withPropertyValues("app.outbox.publisher-enabled=false").run(context -> {
            assertThat(context).hasNotFailed()
                    .doesNotHaveBean(OutboxPublisher.class)
                    .doesNotHaveBean("outboxTaskScheduler")
                    .hasSingleBean(OutboxAdminController.class)
                    .hasSingleBean(FailedOutboxEventsQuery.class)
                    .hasSingleBean(OutboxBacklogMetrics.class)
                    .hasSingleBean(OutboxPurgeService.class)
                    .hasSingleBean(OutboxPurgeSettings.class)
                    .doesNotHaveBean(OutboxPurgeJob.class);
        });
    }

    /**
     * Verifies that setting {@code app.outbox.purge-enabled=true} registers the scheduled {@link OutboxPurgeJob}.
     */
    @Test
    void enablingPurgeRegistersPurgeJob() {
        runner.withPropertyValues("app.outbox.purge-enabled=true").run(context -> {
            assertThat(context).hasNotFailed()
                    .hasSingleBean(OutboxPurgeJob.class)
                    .hasSingleBean(OutboxPurgeService.class)
                    .hasSingleBean(OutboxPurgeSettings.class);
        });
    }

    /**
     * Helper asserting that core admin components and the publisher coexist cleanly.
     *
     * @param context the application context under test
     */
    private void assertAdminAndPublisherRegistered(AssertableApplicationContext context) {
        assertThat(context).hasNotFailed()
                .hasSingleBean(OutboxPublisher.class)
                .hasBean("outboxTaskScheduler")
                .hasSingleBean(OutboxAdminController.class)
                .hasSingleBean(FailedOutboxEventsQuery.class)
                .hasSingleBean(OutboxBacklogMetrics.class)
                .hasSingleBean(OutboxPurgeService.class)
                .hasSingleBean(OutboxPurgeSettings.class);
    }

    @Configuration(proxyBeanMethods = false)
    static class TestDependencies {
        @Bean
        OutboxEventRepository events() {
            return mock(OutboxEventRepository.class);
        }

        @Bean
        KafkaTemplate<String, String> kafkaTemplate() {
            return new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(Map.of(
                    ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:9092")));
        }

        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }

        @Bean
        PlatformTransactionManager transactionManager() {
            return mock(PlatformTransactionManager.class);
        }
    }
}
