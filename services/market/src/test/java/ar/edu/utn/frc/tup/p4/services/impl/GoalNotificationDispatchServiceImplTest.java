package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.GoalEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.GoalProperties;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.GoalNotificationPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalNotificationEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalNotificationStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalNotificationType;
import ar.edu.utn.frc.tup.p4.repositories.GoalNotificationRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GoalNotificationDispatchServiceImplTest {

    private static final Instant NOW_INSTANT = Instant.parse("2026-10-17T12:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW_INSTANT, ZoneId.of("UTC"));
    private static final String TOPIC = "market.events";
    private static final String PRODUCER = "market-service";

    @Mock
    private GoalNotificationRepository goalNotificationRepository;

    @Mock
    private GoalRepository goalRepository;

    @Mock
    private GoalNotificationRecipientResolver recipientResolver;

    @Mock
    private GoalEventPublisher goalEventPublisher;

    @Mock
    private PlatformTransactionManager transactionManager;

    private MessagingProperties messagingProperties;
    private GoalProperties goalProperties;
    private GoalNotificationDispatchServiceImpl dispatchService;

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);

        messagingProperties = new MessagingProperties();
        messagingProperties.setProducer(PRODUCER);
        messagingProperties.getTopics().setMarketEvents(TOPIC);

        goalProperties = new GoalProperties();
        goalProperties.getNotifications().getDispatch().setBatchSize(10);

        dispatchService = new GoalNotificationDispatchServiceImpl(
                goalNotificationRepository,
                goalRepository,
                recipientResolver,
                goalEventPublisher,
                messagingProperties,
                goalProperties,
                transactionTemplate,
                FIXED_CLOCK
        );
    }

    private GoalEntity createGoal(Long id, String courseId) {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(id)
                .goalRef(UUID.randomUUID())
                .courseId(courseId)
                .title("Meta Examen")
                .benefitType(GoalBenefitType.ITEM)
                .itemName("Escudo")
                .targetAmount(new BigDecimal("500.00"))
                .confirmedAmount(new BigDecimal("100.00"))
                .closesAt(LocalDateTime.of(2026, 11, 1, 15, 30))
                .professorId("prof-smith")
                .build();
    }

    private GoalNotificationEntity createNotification(Long id, Long goalId, GoalNotificationType type) {
        return GoalNotificationEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(id)
                .goalId(goalId)
                .eventType(type)
                .confirmedAmount(new BigDecimal("100.00"))
                .closesAt(LocalDateTime.of(2026, 11, 1, 15, 30))
                .status(GoalNotificationStatus.PENDING)
                .attempts(0)
                .createdAt(NOW_INSTANT.minusSeconds(60))
                .build();
    }

    @Test
    @DisplayName("dispatchPendingNotifications: successful dispatch publishes outbox event and marks DISPATCHED")
    void dispatchSuccessPublishesOutboxEventAndMarksDispatched() {
        GoalNotificationEntity notification = createNotification(1L, 10L, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED);
        GoalEntity goal = createGoal(10L, "course-123");

        when(goalNotificationRepository.findByStatusOrderByIdAsc(eq(GoalNotificationStatus.PENDING), any(Pageable.class)))
                .thenReturn(List.of(notification));
        when(goalNotificationRepository.findById(1L)).thenReturn(Optional.of(notification));
        when(goalRepository.findById(10L)).thenReturn(Optional.of(goal));
        when(recipientResolver.resolveRecipients(goal, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED, null))
                .thenReturn(List.of("student-1", "student-2"));

        dispatchService.dispatchPendingNotifications();

        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(goalEventPublisher).publish(eq(TOPIC), eq(TestOrganizations.ORG_A), eq(10L), eq("course-123"), envelopeCaptor.capture());

        EventEnvelope capturedEnvelope = envelopeCaptor.getValue();
        assertThat(capturedEnvelope.eventType()).isEqualTo("COLLECTIVE_GOAL_PUBLISHED");
        assertThat(capturedEnvelope.producer()).isEqualTo(PRODUCER);
        assertThat(capturedEnvelope.timestamp()).isEqualTo(NOW_INSTANT);

        GoalNotificationPayloadDto payload = (GoalNotificationPayloadDto) capturedEnvelope.payload();
        assertThat(payload.goalId()).isEqualTo(goal.getGoalRef());
        assertThat(payload.courseId()).isEqualTo("course-123");
        assertThat(payload.recipientUserIds()).containsExactly("student-1", "student-2");
        assertThat(payload.confirmedAmount()).isEqualTo(100L);

        assertThat(notification.getStatus()).isEqualTo(GoalNotificationStatus.DISPATCHED);
        assertThat(notification.getDispatchedAt()).isEqualTo(NOW_INSTANT);
        verify(goalNotificationRepository).save(notification);
    }

    @Test
    @DisplayName("dispatchPendingNotifications: Cursos failure keeps PENDING, increments attempts, records last_error")
    void dispatchFailureKeepsPendingAndIncrementsAttempts() {
        GoalNotificationEntity notification = createNotification(1L, 10L, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED);
        GoalEntity goal = createGoal(10L, "course-123");

        when(goalNotificationRepository.findByStatusOrderByIdAsc(eq(GoalNotificationStatus.PENDING), any(Pageable.class)))
                .thenReturn(List.of(notification));
        when(goalNotificationRepository.findById(1L)).thenReturn(Optional.of(notification));
        when(goalRepository.findById(10L)).thenReturn(Optional.of(goal));
        when(recipientResolver.resolveRecipients(goal, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED, null))
                .thenThrow(new CourseServiceUnavailableException("Cursos downstream is down"));

        dispatchService.dispatchPendingNotifications();

        verify(goalEventPublisher, never()).publish(any(), any(), any(), any(), any());
        assertThat(notification.getStatus()).isEqualTo(GoalNotificationStatus.PENDING);
        assertThat(notification.getAttempts()).isEqualTo(1);
        assertThat(notification.getLastError()).contains("Cursos downstream is down");
        verify(goalNotificationRepository).save(notification);
    }

    @Test
    @DisplayName("dispatchPendingNotifications: failure on first notification does not stop subsequent notifications in batch")
    void failureOnFirstItemDoesNotStopBatch() {
        GoalNotificationEntity notif1 = createNotification(1L, 10L, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED);
        GoalNotificationEntity notif2 = createNotification(2L, 20L, GoalNotificationType.COLLECTIVE_GOAL_FUNDED);
        GoalEntity goal1 = createGoal(10L, "course-1");
        GoalEntity goal2 = createGoal(20L, "course-2");

        when(goalNotificationRepository.findByStatusOrderByIdAsc(eq(GoalNotificationStatus.PENDING), any(Pageable.class)))
                .thenReturn(List.of(notif1, notif2));
        when(goalNotificationRepository.findById(1L)).thenReturn(Optional.of(notif1));
        when(goalNotificationRepository.findById(2L)).thenReturn(Optional.of(notif2));
        when(goalRepository.findById(10L)).thenReturn(Optional.of(goal1));
        when(goalRepository.findById(20L)).thenReturn(Optional.of(goal2));

        when(recipientResolver.resolveRecipients(goal1, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED, null))
                .thenThrow(new CourseServiceUnavailableException("Temporary timeout"));
        when(recipientResolver.resolveRecipients(goal2, GoalNotificationType.COLLECTIVE_GOAL_FUNDED, null))
                .thenReturn(List.of("prof-smith", "student-1"));

        dispatchService.dispatchPendingNotifications();

        assertThat(notif1.getStatus()).isEqualTo(GoalNotificationStatus.PENDING);
        assertThat(notif1.getAttempts()).isEqualTo(1);

        assertThat(notif2.getStatus()).isEqualTo(GoalNotificationStatus.DISPATCHED);
        assertThat(notif2.getDispatchedAt()).isEqualTo(NOW_INSTANT);
        verify(goalEventPublisher).publish(eq(TOPIC), eq(TestOrganizations.ORG_A), eq(20L), eq("course-2"), any());
    }

    @Test
    @DisplayName("dispatchPendingNotifications: skips notification if already not PENDING")
    void skipsNotificationIfNotPending() {
        GoalNotificationEntity notification = createNotification(1L, 10L, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED);
        notification.setStatus(GoalNotificationStatus.DISPATCHED);

        when(goalNotificationRepository.findByStatusOrderByIdAsc(eq(GoalNotificationStatus.PENDING), any(Pageable.class)))
                .thenReturn(List.of(notification));
        when(goalNotificationRepository.findById(1L)).thenReturn(Optional.of(notification));

        dispatchService.dispatchPendingNotifications();

        verify(goalRepository, never()).findById(any());
        verify(goalEventPublisher, never()).publish(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("dispatch: handles 3000000000.00 without integer overflow")
    void dispatchHandlesLargeAmountsWithoutOverflow() {
        GoalNotificationEntity notification = createNotification(1L, 10L, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED);
        notification.setConfirmedAmount(new BigDecimal("3000000000.00"));
        GoalEntity goal = createGoal(10L, "course-123");
        goal.setTargetAmount(new BigDecimal("3000000000.00"));

        when(goalNotificationRepository.findByStatusOrderByIdAsc(eq(GoalNotificationStatus.PENDING), any(Pageable.class)))
                .thenReturn(List.of(notification));
        when(goalNotificationRepository.findById(1L)).thenReturn(Optional.of(notification));
        when(goalRepository.findById(10L)).thenReturn(Optional.of(goal));
        when(recipientResolver.resolveRecipients(goal, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED, null))
                .thenReturn(List.of("student-1"));

        dispatchService.dispatchPendingNotifications();

        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(goalEventPublisher).publish(eq(TOPIC), eq(TestOrganizations.ORG_A), eq(10L), eq("course-123"), envelopeCaptor.capture());

        GoalNotificationPayloadDto payload = (GoalNotificationPayloadDto) envelopeCaptor.getValue().payload();
        assertThat(payload.targetAmount()).isEqualTo(3_000_000_000L);
        assertThat(payload.confirmedAmount()).isEqualTo(3_000_000_000L);
        assertThat(notification.getStatus()).isEqualTo(GoalNotificationStatus.DISPATCHED);
    }

    @Test
    @DisplayName("dispatch: rejects fractional target amount as non-retryable and marks FAILED")
    void dispatchRejectsFractionalTargetAmount() {
        GoalNotificationEntity notification = createNotification(1L, 10L, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED);
        GoalEntity goal = createGoal(10L, "course-123");
        goal.setTargetAmount(new BigDecimal("500.75"));

        when(goalNotificationRepository.findByStatusOrderByIdAsc(eq(GoalNotificationStatus.PENDING), any(Pageable.class)))
                .thenReturn(List.of(notification));
        when(goalNotificationRepository.findById(1L)).thenReturn(Optional.of(notification));
        when(goalRepository.findById(10L)).thenReturn(Optional.of(goal));
        when(recipientResolver.resolveRecipients(goal, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED, null))
                .thenReturn(List.of("student-1"));

        dispatchService.dispatchPendingNotifications();

        verify(goalEventPublisher, never()).publish(any(), any(), any(), any(), any());
        assertThat(notification.getStatus()).isEqualTo(GoalNotificationStatus.FAILED);
        assertThat(notification.getAttempts()).isEqualTo(1);
        assertThat(notification.getLastError()).contains("Invalid whole-coin amount for target_amount: 500.75");
        verify(goalNotificationRepository).save(notification);
    }

    @Test
    @DisplayName("dispatch: rejects fractional confirmed amount as non-retryable and marks FAILED")
    void dispatchRejectsFractionalConfirmedAmount() {
        GoalNotificationEntity notification = createNotification(1L, 10L, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED);
        notification.setConfirmedAmount(new BigDecimal("100.25"));
        GoalEntity goal = createGoal(10L, "course-123");

        when(goalNotificationRepository.findByStatusOrderByIdAsc(eq(GoalNotificationStatus.PENDING), any(Pageable.class)))
                .thenReturn(List.of(notification));
        when(goalNotificationRepository.findById(1L)).thenReturn(Optional.of(notification));
        when(goalRepository.findById(10L)).thenReturn(Optional.of(goal));
        when(recipientResolver.resolveRecipients(goal, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED, null))
                .thenReturn(List.of("student-1"));

        dispatchService.dispatchPendingNotifications();

        verify(goalEventPublisher, never()).publish(any(), any(), any(), any(), any());
        assertThat(notification.getStatus()).isEqualTo(GoalNotificationStatus.FAILED);
        assertThat(notification.getAttempts()).isEqualTo(1);
        assertThat(notification.getLastError()).contains("Invalid whole-coin amount for confirmed_amount: 100.25");
        verify(goalNotificationRepository).save(notification);
    }

    @Test
    @DisplayName("dispatch: missing collective goal marks notification FAILED")
    void dispatchMissingGoal_marksFailed() {
        GoalNotificationEntity notification = createNotification(1L, 999L, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED);

        when(goalNotificationRepository.findByStatusOrderByIdAsc(eq(GoalNotificationStatus.PENDING), any(Pageable.class)))
                .thenReturn(List.of(notification));
        when(goalNotificationRepository.findById(1L)).thenReturn(Optional.of(notification));
        when(goalRepository.findById(999L)).thenReturn(Optional.empty());

        dispatchService.dispatchPendingNotifications();

        verify(goalEventPublisher, never()).publish(any(), any(), any(), any(), any());
        assertThat(notification.getStatus()).isEqualTo(GoalNotificationStatus.FAILED);
        assertThat(notification.getAttempts()).isEqualTo(1);
        assertThat(notification.getLastError()).contains("Collective goal not found for id: 999");
        verify(goalNotificationRepository).save(notification);
    }

    @Test
    @DisplayName("dispatch: retryable failure below maxAttempts keeps PENDING")
    void dispatchRetryableFailure_belowMaxAttempts_keepsPending() {
        GoalNotificationEntity notification = createNotification(1L, 10L, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED);
        notification.setAttempts(5);
        GoalEntity goal = createGoal(10L, "course-123");

        when(goalNotificationRepository.findByStatusOrderByIdAsc(eq(GoalNotificationStatus.PENDING), any(Pageable.class)))
                .thenReturn(List.of(notification));
        when(goalNotificationRepository.findById(1L)).thenReturn(Optional.of(notification));
        when(goalRepository.findById(10L)).thenReturn(Optional.of(goal));
        when(recipientResolver.resolveRecipients(goal, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED, null))
                .thenThrow(new CourseServiceUnavailableException("Cursos down"));

        dispatchService.dispatchPendingNotifications();

        verify(goalEventPublisher, never()).publish(any(), any(), any(), any(), any());
        assertThat(notification.getStatus()).isEqualTo(GoalNotificationStatus.PENDING);
        assertThat(notification.getAttempts()).isEqualTo(6);
        assertThat(notification.getLastError()).contains("Cursos down");
        verify(goalNotificationRepository).save(notification);
    }

    @Test
    @DisplayName("dispatch: retryable failure exceeding maxAttempts transitions to FAILED")
    void dispatchRetryableFailure_exceedingMaxAttempts_transitionsToFailed() {
        GoalNotificationEntity notification = createNotification(1L, 10L, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED);
        notification.setAttempts(19);
        GoalEntity goal = createGoal(10L, "course-123");

        when(goalNotificationRepository.findByStatusOrderByIdAsc(eq(GoalNotificationStatus.PENDING), any(Pageable.class)))
                .thenReturn(List.of(notification));
        when(goalNotificationRepository.findById(1L)).thenReturn(Optional.of(notification));
        when(goalRepository.findById(10L)).thenReturn(Optional.of(goal));
        when(recipientResolver.resolveRecipients(goal, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED, null))
                .thenThrow(new CourseServiceUnavailableException("Cursos persistent outage"));

        dispatchService.dispatchPendingNotifications();

        verify(goalEventPublisher, never()).publish(any(), any(), any(), any(), any());
        assertThat(notification.getStatus()).isEqualTo(GoalNotificationStatus.FAILED);
        assertThat(notification.getAttempts()).isEqualTo(20);
        assertThat(notification.getLastError()).contains("Cursos persistent outage");
        verify(goalNotificationRepository).save(notification);
    }
}
