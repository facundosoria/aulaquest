package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalCreateRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalExternalBenefitDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalResponseDto;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalNotificationEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalNotificationStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalNotificationType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalNotificationRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

/**
 * Integration test verifying transactional rollback semantics for goal notification intents
 * across all intent-generating flows (US-9479 T02 / Task-9560, US-9479 T04 / Task-9562):
 * if a transaction creating, publishing, closing as failed, cancelling, or notifying 24h
 * closing soon rolls back, the inserted row in {@code goal_notification} is rolled back with it
 * and no row persists.
 */
@SpringBootTest
@DisplayName("US-9479 T04: goal notification intent transactional rollback across all flows")
class GoalNotificationTransactionalTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @Autowired
    private GoalManageService goalManageService;

    @Autowired
    private GoalClosureService goalClosureService;

    @Autowired
    private GoalClosingSoonService goalClosingSoonService;

    @MockitoSpyBean
    private GoalNotificationPublisher goalNotificationPublisher;

    @Autowired
    private GoalRepository goalRepository;

    @Autowired
    private GoalNotificationRepository goalNotificationRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private Clock clock;

    private final List<Long> createdGoalIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
    }

    @AfterEach
    void cleanUp() {
        for (Long goalId : createdGoalIds) {
            List<GoalNotificationEntity> notifs = goalNotificationRepository.findByGoalId(goalId);
            goalNotificationRepository.deleteAll(notifs);
            goalRepository.deleteById(goalId);
        }
        createdGoalIds.clear();
    }

    private GoalCreateRequestDto buildCreateRequest(String title, boolean publish) {
        return GoalCreateRequestDto.builder()
                .title(title)
                .description("Prueba transaccional")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefit(GoalExternalBenefitDto.builder()
                        .title("Puntos examen")
                        .description("1 punto")
                        .build())
                .targetAmount(new BigDecimal("500.00"))
                .contributionMode(GoalContributionMode.FREE)
                .minContribution(new BigDecimal("10.00"))
                .maxPerStudent(new BigDecimal("200.00"))
                .closesAt(LocalDateTime.now(clock).plusDays(10))
                .onFailure(GoalFailurePolicy.REFUND)
                .publish(publish)
                .build();
    }

    private GoalEntity createAndSaveGoal(String courseId, GoalStatus status, LocalDateTime closesAt) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalRef(UUID.randomUUID())
                .courseId(courseId)
                .professorId("prof-tx-flows")
                .title("Meta para Rollback " + UUID.randomUUID())
                .description("Prueba integracion rollback")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefitTitle("Beneficio externo")
                .targetAmount(new BigDecimal("500.00"))
                .committedAmount(BigDecimal.ZERO)
                .confirmedAmount(BigDecimal.ZERO)
                .contributorsCount(0)
                .contributionMode(GoalContributionMode.FREE)
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(closesAt)
                .status(status)
                .deleted(false)
                .publishedAt(status == GoalStatus.OPEN ? LocalDateTime.now(clock).minusDays(1) : null)
                .build();
        GoalEntity saved = goalRepository.save(goal);
        createdGoalIds.add(saved.getId());
        return saved;
    }

    @Test
    @DisplayName("a rolled-back goal creation with publish=true leaves no goal_notification row")
    void createGoalPublished_shouldLeaveNoNotificationRow_whenTransactionRollsBack() {
        String courseId = "COURSE_TX_ROLLBACK";
        String professorId = "prof-tx-rollback";

        Long goalId = transactionTemplate.execute(status -> {
            GoalResponseDto created = goalManageService.create(TestOrganizations.ORG_A, 
                    courseId, professorId, buildCreateRequest("Meta Rollback", true));
            List<GoalNotificationEntity> notifs = goalNotificationRepository.findByGoalId(created.goalId());
            assertThat(notifs).hasSize(1);
            assertThat(notifs.get(0).getStatus()).isEqualTo(GoalNotificationStatus.PENDING);
            assertThat(notifs.get(0).getEventType()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED);

            status.setRollbackOnly();
            return created.goalId();
        });

        List<GoalNotificationEntity> afterRollback = goalNotificationRepository.findByGoalId(goalId);
        assertThat(afterRollback).isEmpty();
        assertThat(goalRepository.findById(goalId)).isEmpty();
    }

    @Test
    @DisplayName("a committed goal creation with publish=true persists the pending goal_notification row")
    void createGoalPublished_shouldPersistNotificationRow_whenTransactionCommits() {
        String courseId = "COURSE_TX_COMMIT";
        String professorId = "prof-tx-commit";

        GoalResponseDto created = goalManageService.create(TestOrganizations.ORG_A, 
                courseId, professorId, buildCreateRequest("Meta Commit", true));
        createdGoalIds.add(created.goalId());

        List<GoalNotificationEntity> afterCommit = goalNotificationRepository.findByGoalId(created.goalId());
        assertThat(afterCommit).hasSize(1);
        GoalNotificationEntity notif = afterCommit.get(0);
        assertThat(notif.getStatus()).isEqualTo(GoalNotificationStatus.PENDING);
        assertThat(notif.getEventType()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED);
        assertThat(notif.getAttempts()).isEqualTo(0);
        assertThat(notif.getDispatchedAt()).isNull();
    }

    @Test
    @DisplayName("a rolled-back draft publication leaves no goal_notification row and retains DRAFT status")
    void publishDraft_shouldLeaveNoNotificationRow_whenTransactionRollsBack() {
        String courseId = "COURSE_TX_PUB_ROLLBACK";
        GoalEntity draftGoal = createAndSaveGoal(courseId, GoalStatus.DRAFT, LocalDateTime.now(clock).plusDays(5));

        transactionTemplate.execute(status -> {
            GoalResponseDto published = goalManageService.publish(TestOrganizations.ORG_A, courseId, draftGoal.getId());
            assertThat(published.status()).isEqualTo(GoalStatus.OPEN);

            List<GoalNotificationEntity> notifs = goalNotificationRepository.findByGoalId(draftGoal.getId());
            assertThat(notifs).hasSize(1);
            assertThat(notifs.get(0).getEventType()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED);

            status.setRollbackOnly();
            return null;
        });

        List<GoalNotificationEntity> afterRollback = goalNotificationRepository.findByGoalId(draftGoal.getId());
        assertThat(afterRollback).isEmpty();

        GoalEntity reloaded = goalRepository.findById(draftGoal.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(GoalStatus.DRAFT);
    }

    @Test
    @DisplayName("a rolled-back failed goal closure leaves no goal_notification row and retains OPEN status")
    void closeGoalFailed_shouldLeaveNoNotificationRow_whenTransactionRollsBack() {
        LocalDateTime now = LocalDateTime.now(clock);
        String courseId = "COURSE_TX_CLOSE_FAIL";
        GoalEntity overdueGoal = createAndSaveGoal(courseId, GoalStatus.OPEN, now.minusHours(2));

        transactionTemplate.execute(status -> {
            goalClosureService.closeGoal(overdueGoal.getId());

            GoalEntity closedGoal = goalRepository.findById(overdueGoal.getId()).orElseThrow();
            assertThat(closedGoal.getStatus()).isEqualTo(GoalStatus.FAILED);

            List<GoalNotificationEntity> notifs = goalNotificationRepository.findByGoalId(overdueGoal.getId());
            assertThat(notifs).hasSize(1);
            assertThat(notifs.get(0).getEventType()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_FAILED);

            status.setRollbackOnly();
            return null;
        });

        List<GoalNotificationEntity> afterRollback = goalNotificationRepository.findByGoalId(overdueGoal.getId());
        assertThat(afterRollback).isEmpty();

        GoalEntity reloaded = goalRepository.findById(overdueGoal.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(GoalStatus.OPEN);
    }

    @Test
    @DisplayName("a rolled-back goal cancellation leaves no goal_notification row and retains OPEN status")
    void cancelGoal_shouldLeaveNoNotificationRow_whenTransactionRollsBack() {
        LocalDateTime now = LocalDateTime.now(clock);
        String courseId = "COURSE_TX_CANCEL";
        GoalEntity activeGoal = createAndSaveGoal(courseId, GoalStatus.OPEN, now.plusDays(7));

        transactionTemplate.execute(status -> {
            GoalResponseDto cancelled = goalManageService.cancel(TestOrganizations.ORG_A, activeGoal.getCourseId(), activeGoal.getId());
            assertThat(cancelled.status()).isEqualTo(GoalStatus.CANCELLED);

            List<GoalNotificationEntity> notifs = goalNotificationRepository.findByGoalId(activeGoal.getId());
            assertThat(notifs).hasSize(1);
            assertThat(notifs.get(0).getEventType()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_CANCELLED);

            status.setRollbackOnly();
            return null;
        });

        List<GoalNotificationEntity> afterRollback = goalNotificationRepository.findByGoalId(activeGoal.getId());
        assertThat(afterRollback).isEmpty();

        GoalEntity reloaded = goalRepository.findById(activeGoal.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(GoalStatus.OPEN);
    }

    @Test
    @DisplayName("a rolled-back 24h closing soon sweep leaves no goal_notification row and leaves flag null")
    void closingSoon_shouldLeaveNoNotificationRow_whenTransactionRollsBack() {
        LocalDateTime now = LocalDateTime.now(clock);
        String courseId = "COURSE_TX_CLOSING_SOON";
        GoalEntity goal = createAndSaveGoal(courseId, GoalStatus.OPEN, now.plusHours(12));

        transactionTemplate.execute(status -> {
            goalClosingSoonService.notifyClosingSoon();

            GoalEntity updated = goalRepository.findById(goal.getId()).orElseThrow();
            assertThat(updated.getClosingSoonNotifiedAt()).isNotNull();

            List<GoalNotificationEntity> notifs = goalNotificationRepository.findByGoalId(goal.getId());
            assertThat(notifs).hasSize(1);
            assertThat(notifs.get(0).getEventType()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_CLOSING_SOON);

            status.setRollbackOnly();
            return null;
        });

        List<GoalNotificationEntity> afterRollback = goalNotificationRepository.findByGoalId(goal.getId());
        assertThat(afterRollback).isEmpty();

        GoalEntity reloaded = goalRepository.findById(goal.getId()).orElseThrow();
        assertThat(reloaded.getClosingSoonNotifiedAt()).isNull();
    }

    @Test
    @DisplayName("failure during closing soon intent publisher rolls back transaction leaving flag null")
    void closingSoon_shouldRollbackAndLeaveFlagNull_whenIntentPublisherFails() {
        LocalDateTime now = LocalDateTime.now(clock);
        String courseId = "COURSE_TX_CLOSING_SOON_FAIL";
        GoalEntity goal = createAndSaveGoal(courseId, GoalStatus.OPEN, now.plusHours(15));

        doThrow(new RuntimeException("Simulated publisher error in closing soon"))
                .when(goalNotificationPublisher)
                .goalClosingSoon(any());

        goalClosingSoonService.notifyClosingSoon();

        List<GoalNotificationEntity> notifs = goalNotificationRepository.findByGoalId(goal.getId());
        assertThat(notifs).isEmpty();

        GoalEntity reloaded = goalRepository.findById(goal.getId()).orElseThrow();
        assertThat(reloaded.getClosingSoonNotifiedAt()).isNull();
    }
}
