package ar.edu.utn.frc.tup.p4.outbox;

import ar.edu.utn.frc.tup.p4.outbox.controller.OutboxAdminController;
import ar.edu.utn.frc.tup.p4.outbox.service.FailedOutboxEventsQuery;
import ar.edu.utn.frc.tup.p4.outbox.service.OutboxBacklogMetrics;
import ar.edu.utn.frc.tup.p4.outbox.service.OutboxPurgeService;
import ar.edu.utn.frc.tup.p4.outbox.service.OutboxPurgeSettings;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * Explicit wiring configuration for the outbox publication and administration capability.
 *
 * <p>In accordance with project architecture guidelines, business components avoid classpath
 * component scanning and instead register explicitly through capability configurations. This
 * configuration imports:
 * <ul>
 *   <li>{@link OutboxPublisher}: Background worker responsible for polling and dispatching pending events to Kafka.</li>
 *   <li>{@link OutboxAdminController}: Administrative REST endpoints for querying failed events and triggering purges.</li>
 *   <li>{@link FailedOutboxEventsQuery}: Read service querying terminal failed outbox events for operator inspection.</li>
 *   <li>{@link OutboxBacklogMetrics}: Publication backlog gauges counting publishable events, their age, and stale claims.</li>
 *   <li>{@link OutboxPurgeSettings}: Externalized configuration parameters defining retention windows and chunk sizes.</li>
 *   <li>{@link OutboxPurgeService}: Transactional service coordinating batch deletion and PostgreSQL advisory locking.</li>
 *   <li>{@link OutboxPurgeJob}: Scheduled task triggering periodic retention cleanup when enabled.</li>
 * </ul>
 * </p>
 */
@SuppressWarnings("PMD.CommentSize")
@Configuration(proxyBeanMethods = false)
@Import({OutboxPublisher.class, OutboxAdminController.class, FailedOutboxEventsQuery.class,
        OutboxBacklogMetrics.class, OutboxPurgeSettings.class, OutboxPurgeService.class, OutboxPurgeJob.class})
public class OutboxConfiguration {
    /** Keeps serial publisher polls independent of remote recovery reads.
     * @return dedicated publisher scheduler
     */
    @Bean
    @ConditionalOnProperty(name = "app.outbox.publisher-enabled", havingValue = "true")
    public ThreadPoolTaskScheduler outboxTaskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("outbox-publisher-");
        return scheduler;
    }
}
