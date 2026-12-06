package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalNotificationEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCancelReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCoinsOutcome;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalNotificationStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalNotificationType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalNotificationRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration test verifying that goal closure triggers transactional failure
 * notification intents and satisfies idempotency requirements (US-9479 T02 / Task-9560).
 */
@SpringBootTest
@DisplayName("Goal closure and failure notification trigger integration")
class GoalClosureNotificationIntegrationTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @Autowired
    private GoalClosureService goalClosureService;

    @Autowired
    private GoalFailureNotificationTrigger goalFailureNotificationTrigger;

    @Autowired
    private GoalRepository goalRepository;

    @Autowired
    private GoalContributionRepository contributionRepository;

    @Autowired
    private GoalNotificationRepository goalNotificationRepository;

    @Autowired
    private Clock clock;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @AfterEach
    void tearDown() {
        goalNotificationRepository.deleteAllInBatch();
        contributionRepository.deleteAllInBatch();
        goalRepository.deleteAllInBatch();
    }

    private GoalEntity createOverdueGoal(GoalFailurePolicy onFailure, BigDecimal confirmed) {
        LocalDateTime now = LocalDateTime.now(clock);
        return goalRepository.save(GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalRef(UUID.randomUUID())
                .courseId("COURSE-FAIL-TEST")
                .professorId("prof-1")
                .title("Meta para Cierre")
                .description("Descripción")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefitTitle("Beneficio externo")
                .targetAmount(new BigDecimal("1000.00"))
                .committedAmount(confirmed)
                .confirmedAmount(confirmed)
                .contributorsCount(confirmed.compareTo(BigDecimal.ZERO) > 0 ? 1 : 0)
                .contributionMode(GoalContributionMode.FREE)
                .onFailure(onFailure)
                .closesAt(now.minusHours(1))
                .status(GoalStatus.OPEN)
                .deleted(false)
                .build());
    }

    @Test
    @DisplayName("closeGoal: overdue goal without contributions transitions to FAILED and creates notification intent")
    void closeGoal_overdueWithoutContributions_shouldPersistFailedNotificationIntent() {
        GoalEntity goal = createOverdueGoal(GoalFailurePolicy.REFUND, BigDecimal.ZERO);

        goalClosureService.closeGoal(goal.getId());

        GoalEntity updatedGoal = goalRepository.findById(goal.getId()).orElseThrow();
        assertThat(updatedGoal.getStatus()).isEqualTo(GoalStatus.FAILED);

        List<GoalNotificationEntity> notifications = goalNotificationRepository.findByGoalId(goal.getId());
        assertThat(notifications).hasSize(1);

        GoalNotificationEntity notification = notifications.get(0);
        assertThat(notification.getEventType()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_FAILED);
        assertThat(notification.getCoinsOutcome()).isEqualTo(GoalCoinsOutcome.REFUNDED);
        assertThat(notification.getStatus()).isEqualTo(GoalNotificationStatus.PENDING);
        assertThat(notification.getConfirmedAmount()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("closeGoal: overdue goal with REFUND contributions transitions to FAILED and creates notification intent")
    void closeGoal_overdueWithRefundContributions_shouldPersistFailedNotificationIntent() {
        GoalEntity goal = createOverdueGoal(GoalFailurePolicy.REFUND, new BigDecimal("250.00"));

        contributionRepository.save(GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goal.getId())
                .studentId("student-1")
                .holdId("hold-999")
                .confirmedAmount(new BigDecimal("250.00"))
                .pendingAmount(BigDecimal.ZERO)
                .status(GoalContributionStatus.HELD)
                .itemStatus(GoalItemDeliveryStatus.NOT_APPLICABLE)
                .build());

        goalClosureService.closeGoal(goal.getId());

        GoalEntity updatedGoal = goalRepository.findById(goal.getId()).orElseThrow();
        assertThat(updatedGoal.getStatus()).isEqualTo(GoalStatus.FAILED);

        List<GoalNotificationEntity> notifications = goalNotificationRepository.findByGoalId(goal.getId());
        assertThat(notifications).hasSize(1);

        GoalNotificationEntity notification = notifications.get(0);
        assertThat(notification.getEventType()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_FAILED);
        assertThat(notification.getCoinsOutcome()).isEqualTo(GoalCoinsOutcome.REFUNDED);
        assertThat(notification.getStatus()).isEqualTo(GoalNotificationStatus.PENDING);
        assertThat(notification.getConfirmedAmount()).isEqualByComparingTo(new BigDecimal("250.00"));
    }

    @Test
    @DisplayName("idempotency: multiple invocations of failure trigger on the same goal produce exactly one intent")
    void multipleFailureTriggerInvocations_shouldProduceOnlyOneNotificationIntent() {
        GoalEntity goal = createOverdueGoal(GoalFailurePolicy.FORFEIT, new BigDecimal("500.00"));

        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        txTemplate.executeWithoutResult(status -> {
            goalFailureNotificationTrigger.onGoalFailedWithForfeit(goal);
        });

        // Second invocation (e.g. from recovery sweep retry)
        txTemplate.executeWithoutResult(status -> {
            goalFailureNotificationTrigger.onGoalFailedWithForfeit(goal);
        });

        List<GoalNotificationEntity> notifications = goalNotificationRepository.findByGoalId(goal.getId());
        assertThat(notifications)
                .as("Should record at most one COLLECTIVE_GOAL_FAILED intent per goal")
                .hasSize(1);

        GoalNotificationEntity notification = notifications.get(0);
        assertThat(notification.getEventType()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_FAILED);
        assertThat(notification.getCoinsOutcome()).isEqualTo(GoalCoinsOutcome.FORFEITED);
    }

    private GoalEntity createActiveGoal(GoalFailurePolicy onFailure, BigDecimal confirmed) {
        LocalDateTime now = LocalDateTime.now(clock);
        return goalRepository.save(GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalRef(UUID.randomUUID())
                .courseId("COURSE-CANCEL-TEST")
                .professorId("prof-1")
                .title("Meta para Cancelación")
                .description("Descripción")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefitTitle("Beneficio externo")
                .targetAmount(new BigDecimal("1000.00"))
                .committedAmount(confirmed)
                .confirmedAmount(confirmed)
                .contributorsCount(confirmed.compareTo(BigDecimal.ZERO) > 0 ? 1 : 0)
                .contributionMode(GoalContributionMode.FREE)
                .onFailure(onFailure)
                .closesAt(now.plusDays(7))
                .status(GoalStatus.OPEN)
                .deleted(false)
                .build());
    }

    @Test
    @DisplayName("cancel: active goal with contributions transitions to CANCELLED and creates notification intent in same tx")
    void cancel_withContributions_shouldPersistCancelledNotificationIntent() {
        GoalEntity goal = createActiveGoal(GoalFailurePolicy.REFUND, new BigDecimal("300.00"));

        contributionRepository.save(GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goal.getId())
                .studentId("student-cancel-1")
                .holdId("hold-cancel-1")
                .confirmedAmount(new BigDecimal("300.00"))
                .pendingAmount(BigDecimal.ZERO)
                .status(GoalContributionStatus.HELD)
                .itemStatus(GoalItemDeliveryStatus.NOT_APPLICABLE)
                .build());

        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        txTemplate.executeWithoutResult(status -> {
            goalClosureService.cancel(goal);
        });

        GoalEntity updatedGoal = goalRepository.findById(goal.getId()).orElseThrow();
        assertThat(updatedGoal.getStatus()).isEqualTo(GoalStatus.CANCELLED);

        List<GoalNotificationEntity> notifications = goalNotificationRepository.findByGoalId(goal.getId());
        assertThat(notifications).hasSize(1);

        GoalNotificationEntity notification = notifications.get(0);
        assertThat(notification.getEventType()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_CANCELLED);
        assertThat(notification.getCoinsOutcome()).isEqualTo(GoalCoinsOutcome.REFUNDED);
        assertThat(notification.getCancelReason()).isEqualTo(GoalCancelReason.PROFESSOR);
        assertThat(notification.getStatus()).isEqualTo(GoalNotificationStatus.PENDING);
        assertThat(notification.getConfirmedAmount()).isEqualByComparingTo(new BigDecimal("300.00"));
    }

    @Test
    @DisplayName("idempotency: multiple invocations of cancel trigger on the same goal produce exactly one intent")
    void multipleCancelledTriggerInvocations_shouldProduceOnlyOneNotificationIntent() {
        GoalEntity goal = createActiveGoal(GoalFailurePolicy.REFUND, new BigDecimal("200.00"));

        TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        txTemplate.executeWithoutResult(status -> {
            goalFailureNotificationTrigger.onGoalCancelled(goal);
        });

        // Second invocation
        txTemplate.executeWithoutResult(status -> {
            goalFailureNotificationTrigger.onGoalCancelled(goal);
        });

        List<GoalNotificationEntity> notifications = goalNotificationRepository.findByGoalId(goal.getId());
        assertThat(notifications)
                .as("Should record at most one COLLECTIVE_GOAL_CANCELLED intent per goal")
                .hasSize(1);

        GoalNotificationEntity notification = notifications.get(0);
        assertThat(notification.getEventType()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_CANCELLED);
        assertThat(notification.getCoinsOutcome()).isEqualTo(GoalCoinsOutcome.REFUNDED);
        assertThat(notification.getCancelReason()).isEqualTo(GoalCancelReason.PROFESSOR);
    }
}
