package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalNotificationEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCancelReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCoinsOutcome;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalNotificationStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalNotificationType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalNotificationRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link GoalNotificationPublisherImpl} (US-9479 T02 / Task-9560).
 */
@ExtendWith(MockitoExtension.class)
class GoalNotificationPublisherImplTest {

    private static final Instant NOW = Instant.parse("2026-10-17T12:00:00Z");
    private static final LocalDateTime CLOSES_AT = LocalDateTime.of(2026, 11, 1, 18, 0);

    @Mock
    private GoalNotificationRepository goalNotificationRepository;

    private Clock clock;
    private GoalNotificationPublisherImpl publisher;

    @BeforeEach
    void setUp() {
        clock = Clock.fixed(NOW, ZoneId.of("UTC"));
        publisher = new GoalNotificationPublisherImpl(goalNotificationRepository, clock);
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
    }

    private GoalEntity createGoal(GoalFailurePolicy onFailure, BigDecimal confirmed) {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(100L)
                .goalRef(UUID.randomUUID())
                .courseId("COURSE_PROG4_2026")
                .professorId("prof-1")
                .title("Meta Colectiva")
                .benefitType(GoalBenefitType.ITEM)
                .itemName("Escudo")
                .targetAmount(BigDecimal.valueOf(1000))
                .committedAmount(confirmed)
                .confirmedAmount(confirmed)
                .contributorsCount(2)
                .contributionMode(GoalContributionMode.FREE)
                .onFailure(onFailure)
                .closesAt(CLOSES_AT)
                .status(GoalStatus.OPEN)
                .deleted(false)
                .build();
    }

    @Test
    @DisplayName("requireActiveTransaction: throws IllegalStateException when no transaction is active")
    void shouldThrowExceptionWhenNoActiveTransaction() {
        GoalEntity goal = createGoal(GoalFailurePolicy.REFUND, BigDecimal.ZERO);

        assertThatThrownBy(() -> publisher.goalPublished(goal))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("GoalNotificationPublisher requires an active transaction");
    }

    @Test
    @DisplayName("goalPublished: records intent with snapshot in active transaction")
    void goalPublished_shouldRecordPendingIntent() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        GoalEntity goal = createGoal(GoalFailurePolicy.REFUND, BigDecimal.valueOf(150));

        publisher.goalPublished(goal);

        ArgumentCaptor<GoalNotificationEntity> captor = ArgumentCaptor.forClass(GoalNotificationEntity.class);
        verify(goalNotificationRepository).save(captor.capture());

        GoalNotificationEntity entity = captor.getValue();
        assertThat(entity.getGoalId()).isEqualTo(100L);
        assertThat(entity.getEventType()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED);
        assertThat(entity.getConfirmedAmount()).isEqualByComparingTo(BigDecimal.valueOf(150));
        assertThat(entity.getClosesAt()).isEqualTo(CLOSES_AT);
        assertThat(entity.getCoinsOutcome()).isNull();
        assertThat(entity.getCancelReason()).isNull();
        assertThat(entity.getStatus()).isEqualTo(GoalNotificationStatus.PENDING);
        assertThat(entity.getAttempts()).isZero();
        assertThat(entity.getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("goalClosingSoon: records intent with snapshot in active transaction")
    void goalClosingSoon_shouldRecordPendingIntent() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        GoalEntity goal = createGoal(GoalFailurePolicy.REFUND, BigDecimal.valueOf(300));

        publisher.goalClosingSoon(goal);

        ArgumentCaptor<GoalNotificationEntity> captor = ArgumentCaptor.forClass(GoalNotificationEntity.class);
        verify(goalNotificationRepository).save(captor.capture());

        GoalNotificationEntity entity = captor.getValue();
        assertThat(entity.getGoalId()).isEqualTo(100L);
        assertThat(entity.getEventType()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_CLOSING_SOON);
        assertThat(entity.getConfirmedAmount()).isEqualByComparingTo(BigDecimal.valueOf(300));
        assertThat(entity.getClosesAt()).isEqualTo(CLOSES_AT);
        assertThat(entity.getCoinsOutcome()).isNull();
        assertThat(entity.getCancelReason()).isNull();
        assertThat(entity.getStatus()).isEqualTo(GoalNotificationStatus.PENDING);
    }

    @Test
    @DisplayName("goalFunded: records intent with snapshot in active transaction")
    void goalFunded_shouldRecordPendingIntent() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        GoalEntity goal = createGoal(GoalFailurePolicy.REFUND, BigDecimal.valueOf(1000));

        publisher.goalFunded(goal);

        ArgumentCaptor<GoalNotificationEntity> captor = ArgumentCaptor.forClass(GoalNotificationEntity.class);
        verify(goalNotificationRepository).save(captor.capture());

        GoalNotificationEntity entity = captor.getValue();
        assertThat(entity.getGoalId()).isEqualTo(100L);
        assertThat(entity.getEventType()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_FUNDED);
        assertThat(entity.getConfirmedAmount()).isEqualByComparingTo(BigDecimal.valueOf(1000));
        assertThat(entity.getClosesAt()).isEqualTo(CLOSES_AT);
        assertThat(entity.getCoinsOutcome()).isNull();
        assertThat(entity.getCancelReason()).isNull();
        assertThat(entity.getStatus()).isEqualTo(GoalNotificationStatus.PENDING);
    }

    @Test
    @DisplayName("goalFailed: records intent with coinsOutcome REFUNDED when onFailure is REFUND")
    void goalFailed_shouldRecordPendingIntentWithRefunded() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        GoalEntity goal = createGoal(GoalFailurePolicy.REFUND, BigDecimal.valueOf(400));

        publisher.goalFailed(goal);

        ArgumentCaptor<GoalNotificationEntity> captor = ArgumentCaptor.forClass(GoalNotificationEntity.class);
        verify(goalNotificationRepository).save(captor.capture());

        GoalNotificationEntity entity = captor.getValue();
        assertThat(entity.getGoalId()).isEqualTo(100L);
        assertThat(entity.getEventType()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_FAILED);
        assertThat(entity.getCoinsOutcome()).isEqualTo(GoalCoinsOutcome.REFUNDED);
        assertThat(entity.getCancelReason()).isNull();
        assertThat(entity.getStatus()).isEqualTo(GoalNotificationStatus.PENDING);
    }

    @Test
    @DisplayName("goalFailed: records intent with coinsOutcome FORFEITED when onFailure is FORFEIT")
    void goalFailed_shouldRecordPendingIntentWithForfeited() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        GoalEntity goal = createGoal(GoalFailurePolicy.FORFEIT, BigDecimal.valueOf(400));

        publisher.goalFailed(goal);

        ArgumentCaptor<GoalNotificationEntity> captor = ArgumentCaptor.forClass(GoalNotificationEntity.class);
        verify(goalNotificationRepository).save(captor.capture());

        GoalNotificationEntity entity = captor.getValue();
        assertThat(entity.getEventType()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_FAILED);
        assertThat(entity.getCoinsOutcome()).isEqualTo(GoalCoinsOutcome.FORFEITED);
        assertThat(entity.getCancelReason()).isNull();
    }

    @Test
    @DisplayName("goalFailed with an outcome: a FORFEIT goal whose holds were released is REFUNDED (#374)")
    void goalFailed_withExplicitOutcome_recordsThatOutcome() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        GoalEntity goal = createGoal(GoalFailurePolicy.FORFEIT, BigDecimal.valueOf(400));

        publisher.goalFailed(goal, GoalCoinsOutcome.REFUNDED);

        ArgumentCaptor<GoalNotificationEntity> captor = ArgumentCaptor.forClass(GoalNotificationEntity.class);
        verify(goalNotificationRepository).save(captor.capture());
        assertThat(captor.getValue().getEventType()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_FAILED);
        assertThat(captor.getValue().getCoinsOutcome()).isEqualTo(GoalCoinsOutcome.REFUNDED);
    }

    @Test
    @DisplayName("goalFailed: skips recording duplicate when intent already exists for goal")
    void goalFailed_shouldSkipDuplicateWhenIntentAlreadyExists() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        GoalEntity goal = createGoal(GoalFailurePolicy.REFUND, BigDecimal.valueOf(400));
        when(goalNotificationRepository.existsByGoalIdAndEventType(100L, GoalNotificationType.COLLECTIVE_GOAL_FAILED))
                .thenReturn(true);

        publisher.goalFailed(goal);

        verify(goalNotificationRepository, never()).save(any());
    }

    @Test
    @DisplayName("goalCancelled: records intent with coinsOutcome REFUNDED and cancelReason in active transaction")
    void goalCancelled_shouldRecordPendingIntentWithCancelReason() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        GoalEntity goal = createGoal(GoalFailurePolicy.FORFEIT, BigDecimal.valueOf(200));

        publisher.goalCancelled(goal, GoalCancelReason.COURSE_ARCHIVED);

        ArgumentCaptor<GoalNotificationEntity> captor = ArgumentCaptor.forClass(GoalNotificationEntity.class);
        verify(goalNotificationRepository).save(captor.capture());

        GoalNotificationEntity entity = captor.getValue();
        assertThat(entity.getGoalId()).isEqualTo(100L);
        assertThat(entity.getEventType()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_CANCELLED);
        assertThat(entity.getCoinsOutcome()).isEqualTo(GoalCoinsOutcome.REFUNDED);
        assertThat(entity.getCancelReason()).isEqualTo(GoalCancelReason.COURSE_ARCHIVED);
        assertThat(entity.getStatus()).isEqualTo(GoalNotificationStatus.PENDING);
    }

    @Test
    @DisplayName("goalCancelled: skips recording duplicate when intent already exists for goal")
    void goalCancelled_shouldSkipDuplicateWhenIntentAlreadyExists() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        GoalEntity goal = createGoal(GoalFailurePolicy.REFUND, BigDecimal.valueOf(400));
        when(goalNotificationRepository.existsByGoalIdAndEventType(100L, GoalNotificationType.COLLECTIVE_GOAL_CANCELLED))
                .thenReturn(true);

        publisher.goalCancelled(goal, GoalCancelReason.PROFESSOR);

        verify(goalNotificationRepository, never()).save(any());
    }
}
