package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributionResponseDto;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.listeners.GoalHoldEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRequestRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.services.GoalContributionService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

/**
 * US-9473 T03: a student's contribution runs against the real goal,
 * contribution, idempotency and outbox tables. The first contribution leaves
 * the row in {@code HOLD_REQUESTED}, the amount committed on the goal, the
 * idempotency record, and one {@code GOAL_CONTRIBUTION} hold command keyed
 * by the student; a retry with the same key writes nothing more. Cursos is
 * mocked; the mock transport answers the command after commit.
 */
@SpringBootTest
@DisplayName("goal-contribution: a contribution persists its row, commitment, record and outbox command")
class GoalContributionServiceImplIntegrationTest {

    private static final String COURSE_ID = "COURSE_GOAL_T03_IT";
    private static final String STUDENT_ID = "usr-student-t03-it";

    @Autowired
    private GoalContributionService goalContributionService;

    @Autowired
    private GoalRepository goalRepository;

    @Autowired
    private GoalContributionRepository goalContributionRepository;

    @Autowired
    private GoalContributionRequestRepository goalContributionRequestRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @MockitoBean
    private CourseMarketAvailabilityService courseMarketAvailabilityService;

    @MockitoBean
    private CourseMembershipService courseMembershipService;

    @MockitoSpyBean
    private GoalHoldEventHandler goalHoldEventHandler;

    private Long goalId;
    private Long contributionId;

    /**
     * Keeps the row in {@code HOLD_REQUESTED} while it is asserted: since
     * US-9473 T04 the loopback's {@code HOLD_CREATED} confirms it on another
     * thread, which {@code GoalHoldEventHandlerImplIntegrationTest} covers.
     */
    @BeforeEach
    void holdTheAnswer() {
        doNothing().when(goalHoldEventHandler).applyHoldResult(any(), any());
    }

    @AfterEach
    void cleanUp() {
        if (contributionId != null) {
            outboxEventRepository.deleteAll(outboxEventRepository.findAll().stream()
                    .filter(row -> contributionId.equals(row.getAggregateId())
                            && OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION.equals(row.getAggregateType()))
                    .toList());
            goalContributionRequestRepository.findByOrganizationIdAndStudentIdAndIdempotencyKey(TestOrganizations.ORG_A, STUDENT_ID, "it-key-1")
                    .ifPresent(goalContributionRequestRepository::delete);
            goalContributionRepository.deleteById(contributionId);
        }
        if (goalId != null) {
            goalRepository.deleteById(goalId);
        }
    }

    @Test
    @DisplayName("contribute: the first contribution writes the row, the commitment, the record and one keyed hold command")
    void contribute_shouldPersistEverything_andReplayWithoutNewRows() {
        GoalEntity goal = goalRepository.save(goal());
        goalId = goal.getId();
        GoalContributionRequestDto request = new GoalContributionRequestDto(new BigDecimal("200"), "it-key-1");

        GoalContributionResponseDto response = goalContributionService.contribute(TestOrganizations.ORG_A, COURSE_ID, goalId, STUDENT_ID, request);
        contributionId = response.contributionId();

        GoalContributionEntity row = goalContributionRepository.findById(contributionId).orElseThrow();
        assertThat(row.getStatus()).isEqualTo(GoalContributionStatus.HOLD_REQUESTED);
        assertThat(row.getPendingAmount()).isEqualByComparingTo("200");
        assertThat(goalRepository.findById(goalId).orElseThrow().getCommittedAmount()).isEqualByComparingTo("200");
        assertThat(goalContributionRequestRepository.findByOrganizationIdAndStudentIdAndIdempotencyKey(TestOrganizations.ORG_A, STUDENT_ID, "it-key-1"))
                .hasValueSatisfying(record -> assertThat(record.getContributionId()).isEqualTo(contributionId));
        List<OutboxEventEntity> commands = outboxEventRepository.findByAggregateIdAndEventType(
                contributionId, "HOLD_CREATE_REQUESTED").stream()
                .filter(command -> OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION.equals(command.getAggregateType()))
                .toList();
        assertThat(commands).singleElement().satisfies(command -> {
            assertThat(command.getMessageKey()).isEqualTo(COURSE_ID + ":" + goal.getGoalRef());
            assertThat(command.getPayload())
                    .contains("\"order_type\":\"COLLECTIVE_PURCHASE\"")
                    .contains("\"order_id\":\"" + goal.getGoalRef() + "\"")
                    .contains("\"ttl_seconds\":");
        });
        verify(goalHoldEventHandler, timeout(5000)).applyHoldResult(eq(contributionId), any());

        GoalContributionResponseDto replay = goalContributionService.contribute(TestOrganizations.ORG_A, COURSE_ID, goalId, STUDENT_ID, request);

        assertThat(replay.contributionId()).isEqualTo(contributionId);
        assertThat(replay.effectiveAmount()).isEqualByComparingTo("200");
        assertThat(outboxEventRepository.findByAggregateIdAndEventType(contributionId, "HOLD_CREATE_REQUESTED")
                .stream().filter(command -> OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION
                        .equals(command.getAggregateType())))
                .hasSize(1);
        assertThat(goalRepository.findById(goalId).orElseThrow().getCommittedAmount()).isEqualByComparingTo("200");
    }

    private static GoalEntity goal() {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .professorId("PROF_T03_IT")
                .goalRef(UUID.randomUUID())
                .title("Meta colectiva del aporte integrado")
                .benefitType(GoalBenefitType.ITEM)
                .targetAmount(new BigDecimal("1200.00"))
                .committedAmount(BigDecimal.ZERO)
                .confirmedAmount(BigDecimal.ZERO)
                .contributionMode(GoalContributionMode.FREE)
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(LocalDateTime.now().plusDays(7))
                .status(GoalStatus.OPEN)
                .deleted(false)
                .build();
    }
}
