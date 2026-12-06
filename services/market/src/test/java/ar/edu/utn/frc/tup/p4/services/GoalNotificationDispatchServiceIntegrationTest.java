package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalCreateRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalExternalBenefitDto;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalNotificationEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalInvalidParametersException;
import ar.edu.utn.frc.tup.p4.models.CohortStudent;
import ar.edu.utn.frc.tup.p4.models.CohortStudentRoster;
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
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.impl.GoalRules;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/**
 * Integration tests for {@link GoalNotificationDispatchService} verifying
 * transactional persistence and atomic outbox writes against real repositories
 * and transaction managers for all notification types (US-9479 T02, US-9479 T04 / Task-9562).
 */
@SpringBootTest
@DisplayName("US-9479: goal notification dispatch service integration")
class GoalNotificationDispatchServiceIntegrationTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @Autowired
    private GoalNotificationDispatchService dispatchService;

    @Autowired
    private GoalManageService goalManageService;

    @MockitoSpyBean
    private GoalNotificationRepository goalNotificationRepository;

    @Autowired
    private GoalRepository goalRepository;

    @Autowired
    private GoalContributionRepository goalContributionRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    private final List<Long> createdNotificationIds = new ArrayList<>();
    private final List<Long> createdGoalIds = new ArrayList<>();
    private final List<Long> createdContributionIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        for (Long contribId : createdContributionIds) {
            goalContributionRepository.deleteById(contribId);
        }
        createdContributionIds.clear();

        for (Long notifId : createdNotificationIds) {
            goalNotificationRepository.deleteById(notifId);
        }
        createdNotificationIds.clear();

        for (Long goalId : createdGoalIds) {
            for (GoalNotificationType type : GoalNotificationType.values()) {
                List<OutboxEventEntity> outboxRows = outboxEventRepository.findByAggregateIdAndEventType(
                        goalId, type.name());
                outboxEventRepository.deleteAll(outboxRows);
            }
            goalRepository.deleteById(goalId);
        }
        createdGoalIds.clear();
    }

    private GoalEntity createAndSaveGoal(String courseId, String professorId) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalRef(UUID.randomUUID())
                .courseId(courseId)
                .title("Meta Examen Final")
                .description("Prueba integracion dispatcher")
                .benefitType(GoalBenefitType.ITEM)
                .itemName("Escudo Protector")
                .targetAmount(new BigDecimal("500.00"))
                .confirmedAmount(new BigDecimal("100.00"))
                .committedAmount(new BigDecimal("100.00"))
                .closesAt(LocalDateTime.now().plusDays(5))
                .contributionMode(GoalContributionMode.FREE)
                .minContribution(new BigDecimal("10.00"))
                .maxPerStudent(new BigDecimal("200.00"))
                .onFailure(GoalFailurePolicy.REFUND)
                .status(GoalStatus.OPEN)
                .professorId(professorId)
                .build();
        GoalEntity saved = goalRepository.save(goal);
        createdGoalIds.add(saved.getId());
        return saved;
    }

    private GoalNotificationEntity createAndSaveNotification(Long goalId) {
        return createAndSaveNotification(goalId, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED,
                new BigDecimal("100.00"), null, null);
    }

    private GoalNotificationEntity createAndSaveNotification(
            Long goalId,
            GoalNotificationType eventType,
            BigDecimal confirmedAmount,
            GoalCoinsOutcome coinsOutcome,
            GoalCancelReason cancelReason) {
        GoalNotificationEntity notif = GoalNotificationEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goalId)
                .eventType(eventType)
                .status(GoalNotificationStatus.PENDING)
                .confirmedAmount(confirmedAmount)
                .coinsOutcome(coinsOutcome)
                .cancelReason(cancelReason)
                .closesAt(LocalDateTime.now().plusDays(5))
                .attempts(0)
                .createdAt(Instant.now())
                .build();
        GoalNotificationEntity saved = goalNotificationRepository.save(notif);
        createdNotificationIds.add(saved.getId());
        return saved;
    }

    private GoalContributionEntity createAndSaveContribution(Long goalId, String studentId, BigDecimal confirmed) {
        GoalContributionEntity contrib = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goalId)
                .studentId(studentId)
                .holdId("hold-" + UUID.randomUUID())
                .confirmedAmount(confirmed)
                .pendingAmount(BigDecimal.ZERO)
                .status(GoalContributionStatus.HELD)
                .itemStatus(GoalItemDeliveryStatus.NOT_APPLICABLE)
                .build();
        GoalContributionEntity saved = goalContributionRepository.save(contrib);
        createdContributionIds.add(saved.getId());
        return saved;
    }

    @Test
    @DisplayName("dispatch: successful execution creates exactly one outbox row and marks DISPATCHED")
    void dispatchSuccess_shouldCreateSingleOutboxRow_andMarkDispatched() throws Exception {
        String courseId = "COURSE_DISPATCH_SUCCESS_" + UUID.randomUUID();
        GoalEntity goal = createAndSaveGoal(courseId, "prof-success");
        GoalNotificationEntity notif = createAndSaveNotification(goal.getId());

        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, courseId))
                .thenReturn(roster("student-1", "student-2"));

        dispatchService.dispatchPendingNotifications();

        GoalNotificationEntity updated = goalNotificationRepository.findById(notif.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(GoalNotificationStatus.DISPATCHED);
        assertThat(updated.getDispatchedAt()).isNotNull();
        assertThat(updated.getAttempts()).isZero();
        assertThat(updated.getLastError()).isNull();

        List<OutboxEventEntity> outboxRows = outboxEventRepository.findByAggregateIdAndEventType(
                goal.getId(), GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED.name());
        assertThat(outboxRows).hasSize(1);
        OutboxEventEntity outbox = outboxRows.get(0);
        assertThat(outbox.getAggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_GOAL);
        assertThat(outbox.getMessageKey()).isEqualTo(courseId);
        assertThat(outbox.getTopic()).isEqualTo("market.events");

        JsonNode root = new ObjectMapper().readTree(outbox.getPayload());
        assertThat(root.path("event_type").asText()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED.name());
        assertThat(root.path("producer").asText()).isEqualTo("market-service");
        assertThat(root.path("event_version").asInt()).isEqualTo(1);
        assertThat(root.path("event_id").asText()).isNotEmpty();
        assertThat(root.path("timestamp").asText()).isNotEmpty();

        JsonNode payload = root.path("payload");
        assertThat(payload.path("target_amount").asLong()).isEqualTo(500L);
        assertThat(payload.path("confirmed_amount").asLong()).isEqualTo(100L);
        assertThat(payload.path("recipient_user_ids")).extracting(JsonNode::asText)
                .containsExactly("student-1", "student-2");
        assertThat(payload.has("coins_outcome")).isFalse();
        assertThat(payload.has("cancel_reason")).isFalse();
    }

    @Test
    @DisplayName("dispatch: CLOSING_SOON creates outbox row without coins_outcome or cancel_reason")
    void dispatchClosingSoon_shouldCreateOutboxRowWithoutCoinsOutcomeOrCancelReason() throws Exception {
        String courseId = "COURSE_DISPATCH_CLOSING_SOON_" + UUID.randomUUID();
        GoalEntity goal = createAndSaveGoal(courseId, "prof-closing-soon");
        GoalNotificationEntity notif = createAndSaveNotification(
                goal.getId(), GoalNotificationType.COLLECTIVE_GOAL_CLOSING_SOON,
                new BigDecimal("450.00"), null, null);

        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, courseId))
                .thenReturn(roster("student-1", "student-2"));

        dispatchService.dispatchPendingNotifications();

        GoalNotificationEntity updated = goalNotificationRepository.findById(notif.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(GoalNotificationStatus.DISPATCHED);
        assertThat(updated.getDispatchedAt()).isNotNull();

        List<OutboxEventEntity> outboxRows = outboxEventRepository.findByAggregateIdAndEventType(
                goal.getId(), GoalNotificationType.COLLECTIVE_GOAL_CLOSING_SOON.name());
        assertThat(outboxRows).hasSize(1);
        OutboxEventEntity outbox = outboxRows.get(0);
        assertThat(outbox.getAggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_GOAL);
        assertThat(outbox.getMessageKey()).isEqualTo(courseId);
        assertThat(outbox.getTopic()).isEqualTo("market.events");

        JsonNode root = new ObjectMapper().readTree(outbox.getPayload());
        assertThat(root.path("event_type").asText()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_CLOSING_SOON.name());
        assertThat(root.path("producer").asText()).isEqualTo("market-service");
        assertThat(root.path("event_version").asInt()).isEqualTo(1);
        assertThat(root.path("event_id").asText()).isNotEmpty();

        JsonNode payload = root.path("payload");
        assertThat(payload.path("target_amount").asLong()).isEqualTo(500L);
        assertThat(payload.path("confirmed_amount").asLong()).isEqualTo(450L);
        assertThat(payload.path("recipient_user_ids")).extracting(JsonNode::asText)
                .containsExactly("student-1", "student-2");
        assertThat(payload.has("coins_outcome")).isFalse();
        assertThat(payload.has("cancel_reason")).isFalse();
    }

    @Test
    @DisplayName("dispatch: FUNDED creates outbox row for contributors and professor without coins_outcome or cancel_reason")
    void dispatchFunded_shouldCreateOutboxRowWithoutCoinsOutcomeOrCancelReason() throws Exception {
        String courseId = "COURSE_DISPATCH_FUNDED_" + UUID.randomUUID();
        GoalEntity goal = createAndSaveGoal(courseId, "prof-funded");
        createAndSaveContribution(goal.getId(), "student-1", new BigDecimal("300.00"));
        createAndSaveContribution(goal.getId(), "student-2", new BigDecimal("200.00"));

        GoalNotificationEntity notif = createAndSaveNotification(
                goal.getId(), GoalNotificationType.COLLECTIVE_GOAL_FUNDED,
                new BigDecimal("500.00"), null, null);

        dispatchService.dispatchPendingNotifications();

        GoalNotificationEntity updated = goalNotificationRepository.findById(notif.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(GoalNotificationStatus.DISPATCHED);

        List<OutboxEventEntity> outboxRows = outboxEventRepository.findByAggregateIdAndEventType(
                goal.getId(), GoalNotificationType.COLLECTIVE_GOAL_FUNDED.name());
        assertThat(outboxRows).hasSize(1);
        OutboxEventEntity outbox = outboxRows.get(0);
        assertThat(outbox.getAggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_GOAL);
        assertThat(outbox.getMessageKey()).isEqualTo(courseId);
        assertThat(outbox.getTopic()).isEqualTo("market.events");

        JsonNode root = new ObjectMapper().readTree(outbox.getPayload());
        assertThat(root.path("event_type").asText()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_FUNDED.name());
        assertThat(root.path("producer").asText()).isEqualTo("market-service");
        assertThat(root.path("event_version").asInt()).isEqualTo(1);
        assertThat(root.path("event_id").asText()).isNotEmpty();

        JsonNode payload = root.path("payload");
        assertThat(payload.path("target_amount").asLong()).isEqualTo(500L);
        assertThat(payload.path("confirmed_amount").asLong()).isEqualTo(500L);
        assertThat(payload.path("recipient_user_ids")).extracting(JsonNode::asText)
                .containsExactly("prof-funded", "student-1", "student-2");
        assertThat(payload.has("coins_outcome")).isFalse();
        assertThat(payload.has("cancel_reason")).isFalse();
    }

    @Test
    @DisplayName("dispatch: FAILED creates outbox row with coins_outcome and no cancel_reason")
    void dispatchFailed_shouldCreateOutboxRowWithCoinsOutcomeAndNoCancelReason() throws Exception {
        String courseId = "COURSE_DISPATCH_FAILED_" + UUID.randomUUID();
        GoalEntity goal = createAndSaveGoal(courseId, "prof-failed");
        createAndSaveContribution(goal.getId(), "student-1", new BigDecimal("200.00"));

        GoalNotificationEntity notif = createAndSaveNotification(
                goal.getId(), GoalNotificationType.COLLECTIVE_GOAL_FAILED,
                new BigDecimal("200.00"), GoalCoinsOutcome.REFUNDED, null);

        dispatchService.dispatchPendingNotifications();

        GoalNotificationEntity updated = goalNotificationRepository.findById(notif.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(GoalNotificationStatus.DISPATCHED);

        List<OutboxEventEntity> outboxRows = outboxEventRepository.findByAggregateIdAndEventType(
                goal.getId(), GoalNotificationType.COLLECTIVE_GOAL_FAILED.name());
        assertThat(outboxRows).hasSize(1);
        OutboxEventEntity outbox = outboxRows.get(0);

        JsonNode root = new ObjectMapper().readTree(outbox.getPayload());
        assertThat(root.path("event_type").asText()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_FAILED.name());
        assertThat(root.path("producer").asText()).isEqualTo("market-service");
        assertThat(root.path("event_version").asInt()).isEqualTo(1);
        assertThat(root.path("event_id").asText()).isNotEmpty();

        JsonNode payload = root.path("payload");
        assertThat(payload.path("target_amount").asLong()).isEqualTo(500L);
        assertThat(payload.path("confirmed_amount").asLong()).isEqualTo(200L);
        assertThat(payload.path("coins_outcome").asText()).isEqualTo("REFUNDED");
        assertThat(payload.path("recipient_user_ids")).extracting(JsonNode::asText)
                .containsExactly("prof-failed", "student-1");
        assertThat(payload.has("cancel_reason")).isFalse();
    }

    @Test
    @DisplayName("dispatch: CANCELLED creates outbox row with coins_outcome and cancel_reason")
    void dispatchCancelled_shouldCreateOutboxRowWithCoinsOutcomeAndCancelReason() throws Exception {
        String courseId = "COURSE_DISPATCH_CANCELLED_" + UUID.randomUUID();
        GoalEntity goal = createAndSaveGoal(courseId, "prof-cancelled");
        createAndSaveContribution(goal.getId(), "student-1", new BigDecimal("150.00"));

        GoalNotificationEntity notif = createAndSaveNotification(
                goal.getId(), GoalNotificationType.COLLECTIVE_GOAL_CANCELLED,
                new BigDecimal("150.00"), GoalCoinsOutcome.REFUNDED, GoalCancelReason.PROFESSOR);

        dispatchService.dispatchPendingNotifications();

        GoalNotificationEntity updated = goalNotificationRepository.findById(notif.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(GoalNotificationStatus.DISPATCHED);

        List<OutboxEventEntity> outboxRows = outboxEventRepository.findByAggregateIdAndEventType(
                goal.getId(), GoalNotificationType.COLLECTIVE_GOAL_CANCELLED.name());
        assertThat(outboxRows).hasSize(1);
        OutboxEventEntity outbox = outboxRows.get(0);

        JsonNode root = new ObjectMapper().readTree(outbox.getPayload());
        assertThat(root.path("event_type").asText()).isEqualTo(GoalNotificationType.COLLECTIVE_GOAL_CANCELLED.name());
        assertThat(root.path("producer").asText()).isEqualTo("market-service");
        assertThat(root.path("event_version").asInt()).isEqualTo(1);
        assertThat(root.path("event_id").asText()).isNotEmpty();

        JsonNode payload = root.path("payload");
        assertThat(payload.path("target_amount").asLong()).isEqualTo(500L);
        assertThat(payload.path("confirmed_amount").asLong()).isEqualTo(150L);
        assertThat(payload.path("coins_outcome").asText()).isEqualTo("REFUNDED");
        assertThat(payload.path("cancel_reason").asText()).isEqualTo("PROFESSOR");
        assertThat(payload.path("recipient_user_ids")).extracting(JsonNode::asText)
                .containsExactly("student-1");
    }

    @Test
    @DisplayName("dispatch: Cursos failure produces no outbox row and increments attempts")
    void dispatchFailureOnCourseClient_shouldNotCreateOutboxRow_andKeepPendingWithAttempts() {
        String courseId = "COURSE_DISPATCH_FAIL_" + UUID.randomUUID();
        GoalEntity goal = createAndSaveGoal(courseId, "prof-fail");
        GoalNotificationEntity notif = createAndSaveNotification(goal.getId());

        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, courseId))
                .thenThrow(new CourseServiceUnavailableException("Cursos downstream unavailable"));

        dispatchService.dispatchPendingNotifications();

        List<OutboxEventEntity> outboxRows = outboxEventRepository.findByAggregateIdAndEventType(
                goal.getId(), GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED.name());
        assertThat(outboxRows).isEmpty();

        GoalNotificationEntity updated = goalNotificationRepository.findById(notif.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(GoalNotificationStatus.PENDING);
        assertThat(updated.getAttempts()).isEqualTo(1);
        assertThat(updated.getLastError()).contains("Cursos downstream unavailable");
        assertThat(updated.getDispatchedAt()).isNull();
    }

    @Test
    @DisplayName("dispatch: failure after outbox write rolls back outbox row and records failure")
    void dispatchFailureAfterOutboxWrite_shouldRollbackOutboxRow_andRecordFailure() {
        String courseId = "COURSE_DISPATCH_ROLLBACK_" + UUID.randomUUID();
        GoalEntity goal = createAndSaveGoal(courseId, "prof-rollback");
        GoalNotificationEntity notif = createAndSaveNotification(goal.getId());

        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, courseId))
                .thenReturn(roster("student-1"));

        doThrow(new RuntimeException("Simulated commit failure after outbox"))
                .when(goalNotificationRepository)
                .save(argThat(n -> n != null && n.getStatus() == GoalNotificationStatus.DISPATCHED));

        dispatchService.dispatchPendingNotifications();

        List<OutboxEventEntity> outboxRows = outboxEventRepository.findByAggregateIdAndEventType(
                goal.getId(), GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED.name());
        assertThat(outboxRows).isEmpty();

        GoalNotificationEntity updated = goalNotificationRepository.findById(notif.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(GoalNotificationStatus.PENDING);
        assertThat(updated.getAttempts()).isEqualTo(1);
        assertThat(updated.getLastError()).contains("Simulated commit failure after outbox");
    }

    @Test
    @DisplayName("dispatch: concurrent executions produce exactly one outbox row due to optimistic locking")
    void concurrentDispatches_shouldProduceExactlyOneOutboxRow_andMarkDispatched() throws Exception {
        String courseId = "COURSE_DISPATCH_CONCURRENT_" + UUID.randomUUID();
        GoalEntity goal = createAndSaveGoal(courseId, "prof-concurrent");
        GoalNotificationEntity notif = createAndSaveNotification(goal.getId());

        CountDownLatch bothInCohortClient = new CountDownLatch(2);
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, courseId)).thenAnswer(inv -> {
            bothInCohortClient.countDown();
            boolean arrived = bothInCohortClient.await(5, TimeUnit.SECONDS);
            assertThat(arrived).as("Both concurrent threads must reach barrier to compete").isTrue();
            return roster("student-1");
        });

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> f1 = executor.submit(() -> dispatchService.dispatchPendingNotifications());
            Future<?> f2 = executor.submit(() -> dispatchService.dispatchPendingNotifications());

            f1.get(10, TimeUnit.SECONDS);
            f2.get(10, TimeUnit.SECONDS);
        } finally {
            executor.shutdown();
        }

        List<OutboxEventEntity> outboxRows = outboxEventRepository.findByAggregateIdAndEventType(
                goal.getId(), GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED.name());
        assertThat(outboxRows).hasSize(1);

        GoalNotificationEntity updated = goalNotificationRepository.findById(notif.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(GoalNotificationStatus.DISPATCHED);
        assertThat(updated.getVersion()).isEqualTo(1L);
    }

    @Test
    @DisplayName("create: fractional target amount 500.75 rejected without persisting goal or intent")
    void creationWithFractionalTargetAmount_isRejected_andPersistsNeitherGoalNorIntent() {
        String courseId = "COURSE_FRACTION_" + UUID.randomUUID();
        long initialGoalsCount = goalRepository.count();
        long initialNotifsCount = goalNotificationRepository.count();

        GoalCreateRequestDto request = GoalCreateRequestDto.builder()
                .title("Fractional Goal")
                .description("Goal with fraction")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefit(GoalExternalBenefitDto.builder()
                        .title("External")
                        .description("External benefit")
                        .build())
                .targetAmount(new BigDecimal("500.75"))
                .contributionMode(GoalContributionMode.FREE)
                .closesAt(LocalDateTime.now().plusDays(10))
                .publish(true)
                .build();

        assertThatThrownBy(() -> goalManageService.create(TestOrganizations.ORG_A, courseId, "prof-1", request))
                .isInstanceOf(GoalInvalidParametersException.class)
                .satisfies(ex -> {
                    GoalInvalidParametersException e = (GoalInvalidParametersException) ex;
                    assertThat(e.getErrors()).anyMatch(err ->
                            GoalRules.FIELD_TARGET_AMOUNT.equals(err.getField()));
                });

        assertThat(goalRepository.count()).isEqualTo(initialGoalsCount);
        assertThat(goalNotificationRepository.count()).isEqualTo(initialNotifsCount);
    }

    @Test
    @DisplayName("dispatch: non-retryable error marks intent FAILED and writes no outbox row")
    void nonRetryableFailure_shouldMarkIntentFailed_andWriteNoOutbox() {
        String courseId = "COURSE_DISPATCH_NONRETRYABLE_" + UUID.randomUUID();
        GoalEntity goal = createAndSaveGoal(courseId, "prof-poison");
        GoalNotificationEntity notif = GoalNotificationEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goal.getId())
                .eventType(GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED)
                .confirmedAmount(new BigDecimal("123.45"))
                .closesAt(LocalDateTime.now().plusDays(7))
                .status(GoalNotificationStatus.PENDING)
                .attempts(0)
                .createdAt(Instant.now())
                .build();
        notif = goalNotificationRepository.save(notif);
        createdNotificationIds.add(notif.getId());

        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, courseId)).thenReturn(roster("student-1"));

        dispatchService.dispatchPendingNotifications();

        List<OutboxEventEntity> outboxRows = outboxEventRepository.findByAggregateIdAndEventType(
                goal.getId(), GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED.name());
        assertThat(outboxRows).isEmpty();

        GoalNotificationEntity updated = goalNotificationRepository.findById(notif.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(GoalNotificationStatus.FAILED);
        assertThat(updated.getAttempts()).isEqualTo(1);
        assertThat(updated.getLastError()).contains("Invalid whole-coin amount for confirmed_amount: 123.45");
    }

    @Test
    @DisplayName("dispatch: retryable failure exceeding max-attempts marks intent FAILED")
    void retryableFailureExceedingMaxAttempts_shouldMarkIntentFailed() {
        String courseId = "COURSE_DISPATCH_MAX_ATTEMPTS_" + UUID.randomUUID();
        GoalEntity goal = createAndSaveGoal(courseId, "prof-max-attempts");
        GoalNotificationEntity notif = GoalNotificationEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goal.getId())
                .eventType(GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED)
                .confirmedAmount(BigDecimal.ZERO)
                .closesAt(LocalDateTime.now().plusDays(7))
                .status(GoalNotificationStatus.PENDING)
                .attempts(19)
                .createdAt(Instant.now())
                .build();
        notif = goalNotificationRepository.save(notif);
        createdNotificationIds.add(notif.getId());

        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, courseId))
                .thenThrow(new CourseServiceUnavailableException("Cursos permanently down"));

        dispatchService.dispatchPendingNotifications();

        List<OutboxEventEntity> outboxRows = outboxEventRepository.findByAggregateIdAndEventType(
                goal.getId(), GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED.name());
        assertThat(outboxRows).isEmpty();

        GoalNotificationEntity updated = goalNotificationRepository.findById(notif.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(GoalNotificationStatus.FAILED);
        assertThat(updated.getAttempts()).isEqualTo(20);
        assertThat(updated.getLastError()).contains("Cursos permanently down");
    }

    @Test
    @DisplayName("dispatch: FAILED intent is skipped on subsequent ticks and later intents are dispatched")
    void failedIntentIsSkipped_andSubsequentIntentsDispatched() {
        String course1 = "COURSE_FAILED_SKIP_1_" + UUID.randomUUID();
        GoalEntity goal1 = createAndSaveGoal(course1, "prof-1");
        GoalNotificationEntity failedNotif = GoalNotificationEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goal1.getId())
                .eventType(GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED)
                .confirmedAmount(new BigDecimal("99.99"))
                .closesAt(LocalDateTime.now().plusDays(7))
                .status(GoalNotificationStatus.PENDING)
                .attempts(0)
                .createdAt(Instant.now())
                .build();
        failedNotif = goalNotificationRepository.save(failedNotif);
        createdNotificationIds.add(failedNotif.getId());

        String course2 = "COURSE_FAILED_SKIP_2_" + UUID.randomUUID();
        GoalEntity goal2 = createAndSaveGoal(course2, "prof-2");
        GoalNotificationEntity validNotif = createAndSaveNotification(goal2.getId());

        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, course1)).thenReturn(roster("student-1"));
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, course2)).thenReturn(roster("student-2"));

        dispatchService.dispatchPendingNotifications();

        GoalNotificationEntity updatedFailed = goalNotificationRepository.findById(failedNotif.getId()).orElseThrow();
        assertThat(updatedFailed.getStatus()).isEqualTo(GoalNotificationStatus.FAILED);
        assertThat(updatedFailed.getAttempts()).isEqualTo(1);

        GoalNotificationEntity updatedValid = goalNotificationRepository.findById(validNotif.getId()).orElseThrow();
        assertThat(updatedValid.getStatus()).isEqualTo(GoalNotificationStatus.DISPATCHED);

        List<OutboxEventEntity> outboxGoal2 = outboxEventRepository.findByAggregateIdAndEventType(
                goal2.getId(), GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED.name());
        assertThat(outboxGoal2).hasSize(1);

        String course3 = "COURSE_FAILED_SKIP_3_" + UUID.randomUUID();
        GoalEntity goal3 = createAndSaveGoal(course3, "prof-3");
        GoalNotificationEntity validNotif2 = createAndSaveNotification(goal3.getId());
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, course3)).thenReturn(roster("student-3"));

        dispatchService.dispatchPendingNotifications();

        GoalNotificationEntity recheckFailed = goalNotificationRepository.findById(failedNotif.getId()).orElseThrow();
        assertThat(recheckFailed.getStatus()).isEqualTo(GoalNotificationStatus.FAILED);
        assertThat(recheckFailed.getAttempts()).isEqualTo(1);

        GoalNotificationEntity updatedValid2 = goalNotificationRepository.findById(validNotif2.getId()).orElseThrow();
        assertThat(updatedValid2.getStatus()).isEqualTo(GoalNotificationStatus.DISPATCHED);
        List<OutboxEventEntity> outboxGoal3 = outboxEventRepository.findByAggregateIdAndEventType(
                goal3.getId(), GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED.name());
        assertThat(outboxGoal3).hasSize(1);
    }

    private static CohortStudentRoster roster(String... ids) {
        return new CohortStudentRoster(true,
                Arrays.stream(ids).map(id -> new CohortStudent(id, null)).toList());
    }
}
