package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.GoalNotificationPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link MockGoalEventPublisher} (US-9479 T02 / Task-9560).
 */
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class MockGoalEventPublisherTest {

    private static final String TOPIC = "market.events";

    @Mock
    private OutboxGoalEventPublisher outboxGoalEventPublisher;

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private PlatformTransactionManager transactionManager;

    private ThreadPoolTaskExecutor executor;
    private MockGoalEventPublisher publisher;

    private ch.qos.logback.classic.Logger publisherLogger;
    private ch.qos.logback.classic.Level originalPublisherLogLevel;

    @BeforeEach
    void setUp() {
        executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("goal-loopback-test-");
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.initialize();

        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));

        publisher = new MockGoalEventPublisher(outboxGoalEventPublisher, new LoopbackDispatcher(executor),
                outboxEventRepository, new TransactionTemplate(transactionManager));

        publisherLogger = (ch.qos.logback.classic.Logger)
                org.slf4j.LoggerFactory.getLogger(MockGoalEventPublisher.class);
        originalPublisherLogLevel = publisherLogger.getLevel();
        publisherLogger.setLevel(ch.qos.logback.classic.Level.INFO);
    }

    @AfterEach
    void tearDown() {
        publisherLogger.setLevel(originalPublisherLogLevel);
        executor.shutdown();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("publish: writes through OutboxGoalEventPublisher, then after commit logs [MOCK] "
            + "and marks the row processed")
    void publish_shouldWriteOutboxRow_thenAfterCommitMarkProcessedAndLogMock(CapturedOutput output)
            throws InterruptedException {
        GoalNotificationPayloadDto payload = GoalNotificationPayloadDto.builder()
                .goalId(UUID.randomUUID())
                .courseId("COURSE_PROG4_2026")
                .title("Meta 1")
                .benefitType(GoalBenefitType.ITEM)
                .benefitTitle("Escudo")
                .targetAmount(500L)
                .confirmedAmount(0L)
                .closesAt(Instant.now())
                .professorId("prof-1")
                .recipientUserIds(List.of("student-1"))
                .build();
        EventEnvelope<GoalNotificationPayloadDto> envelope =
                EventEnvelope.of("COLLECTIVE_GOAL_PUBLISHED", "market-service", payload);
        OutboxEventEntity row = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(envelope.eventId())
                .aggregateType(OutboxEventEntity.AGGREGATE_GOAL)
                .aggregateId(42L)
                .messageKey("COURSE_PROG4_2026")
                .topic(TOPIC)
                .eventType("COLLECTIVE_GOAL_PUBLISHED")
                .payload("{}")
                .createdAt(Instant.now())
                .processed(false)
                .build();
        when(outboxEventRepository.findById(envelope.eventId())).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();

        publisher.publish(TOPIC, TestOrganizations.ORG_A, 42L, "COURSE_PROG4_2026", envelope);

        verify(outboxGoalEventPublisher).publish(TOPIC, TestOrganizations.ORG_A, 42L, "COURSE_PROG4_2026", envelope);
        assertThat(row.isProcessed()).isFalse();

        TransactionSynchronizationUtils.triggerAfterCommit();
        TransactionSynchronizationManager.clearSynchronization();

        awaitDelivery(row);
        assertThat(row.isProcessed()).isTrue();
        assertThat(output.getAll()).contains("[MOCK]").contains("COLLECTIVE_GOAL_PUBLISHED");
    }

    private void awaitDelivery(OutboxEventEntity row) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 2000;
        while (!row.isProcessed() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
    }
}
