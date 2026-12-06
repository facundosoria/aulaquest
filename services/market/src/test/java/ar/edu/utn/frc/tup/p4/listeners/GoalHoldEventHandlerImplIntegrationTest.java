package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.support.TestProcessedEvents;
import ar.edu.utn.frc.tup.p4.clients.impl.MockBankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributionRequestDto;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRequestRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.services.GoalContributionService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

/**
 * US-9473 T04: Accounting's answers, delivered by the mock transport's
 * loopback or by hand through {@link AccountingHoldEventHandler}, move a real
 * contribution and its goal: a created hold is confirmed, an increase adds
 * to it, a rejection gives the commitment back, a duplicated answer is
 * applied once, and a hold that arrives after the goal failed is released
 * with {@code COLLECTIVE_LATE_CONTRIBUTION}. Cursos is mocked.
 */
@SpringBootTest
@DisplayName("goal-contribution: Accounting's hold answers move real contributions and goals")
class GoalHoldEventHandlerImplIntegrationTest {

    private static final String COURSE_ID = "COURSE_GOAL_T04_IT";
    private static final String STUDENT_ID = "usr-student-t04-it";
    private static final Duration WAIT = Duration.ofSeconds(10);

    @Autowired
    private GoalContributionService goalContributionService;

    @Autowired
    private AccountingHoldEventHandler accountingHoldEventHandler;

    @Autowired
    private GoalRepository goalRepository;

    @Autowired
    private GoalContributionRepository goalContributionRepository;

    @Autowired
    private GoalContributionRequestRepository goalContributionRequestRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @MockitoBean
    private CourseMarketAvailabilityService courseMarketAvailabilityService;

    @MockitoBean
    private CourseMembershipService courseMembershipService;

    @MockitoSpyBean
    private GoalHoldEventHandler goalHoldEventHandler;

    private final List<Long> goalIds = new ArrayList<>();
    private final List<Long> contributionIds = new ArrayList<>();
    private final List<String[]> requestKeys = new ArrayList<>();
    private final List<UUID> eventIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        outboxEventRepository.deleteAll(outboxEventRepository.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION.equals(row.getAggregateType())
                        && contributionIds.contains(row.getAggregateId()))
                .toList());
        requestKeys.forEach(key -> goalContributionRequestRepository
                .findByOrganizationIdAndStudentIdAndIdempotencyKey(TestOrganizations.ORG_A, key[0], key[1])
                .ifPresent(goalContributionRequestRepository::delete));
        eventIds.forEach(id -> TestProcessedEvents.delete(processedEventRepository, id));
        contributionIds.forEach(goalContributionRepository::deleteById);
        goalIds.forEach(goalRepository::deleteById);
    }

    @Test
    @DisplayName("a created hold confirms the first contribution and an increase adds to it with one contributor")
    void createdAndIncreasedHoldsAreConfirmed() {
        Long goalId = newGoal();

        Long contributionId = contribute(goalId, STUDENT_ID, 200, "t04-key-1");
        await().atMost(WAIT).untilAsserted(() -> assertThat(statusOf(contributionId))
                .isEqualTo(GoalContributionStatus.HELD));
        GoalContributionEntity first = goalContributionRepository.findById(contributionId).orElseThrow();
        assertThat(first.getConfirmedAmount()).isEqualByComparingTo("200");
        assertThat(first.getHoldId()).isNotBlank();
        assertGoal(goalId, "200", "200", 1);

        contribute(goalId, STUDENT_ID, 100, "t04-key-2");
        await().atMost(WAIT).untilAsserted(() -> assertThat(goalContributionRepository.findById(contributionId)
                .orElseThrow().getConfirmedAmount()).isEqualByComparingTo("300"));
        GoalContributionEntity increased = goalContributionRepository.findById(contributionId).orElseThrow();
        assertThat(increased.getStatus()).isEqualTo(GoalContributionStatus.HELD);
        assertThat(increased.getHoldId()).isEqualTo(first.getHoldId());
        assertGoal(goalId, "300", "300", 1);
    }

    @Test
    @DisplayName("a rejected first contribution is REJECTED and its amount is available again")
    void rejectedHoldGivesTheCommitmentBack() {
        Long goalId = newGoal();

        Long contributionId = contribute(goalId, MockBankHoldClient.INSUFFICIENT_FUNDS_STUDENT_ID, 200,
                "t04-key-rejected");

        await().atMost(WAIT).untilAsserted(() -> assertThat(statusOf(contributionId))
                .isEqualTo(GoalContributionStatus.REJECTED));
        assertGoal(goalId, "0", "0", 0);
    }

    @Test
    @DisplayName("the same HOLD_CREATED delivered twice confirms the contribution once")
    void duplicatedAnswerIsAppliedOnce() {
        Long goalId = newGoal();
        Long contributionId = contribute(goalId, MockBankHoldClient.BANK_TIMEOUT_STUDENT_ID, 200, "t04-key-dup");
        verify(goalHoldEventHandler, timeout(WAIT.toMillis())).applyHoldExpired(eq(contributionId), any());
        EventEnvelope<HoldEventDto> created = holdCreated(contributionId, "hld-t04-dup-" + UUID.randomUUID());

        accountingHoldEventHandler.handle(created);
        accountingHoldEventHandler.handle(created);

        assertThat(statusOf(contributionId)).isEqualTo(GoalContributionStatus.HELD);
        assertGoal(goalId, "200", "200", 1);
    }

    @Test
    @DisplayName("a HOLD_CREATED after the goal failed is RELEASED and released with COLLECTIVE_LATE_CONTRIBUTION")
    void lateHoldIsReleased() {
        Long goalId = newGoal();
        Long contributionId = contribute(goalId, MockBankHoldClient.BANK_TIMEOUT_STUDENT_ID, 200, "t04-key-late");
        verify(goalHoldEventHandler, timeout(WAIT.toMillis())).applyHoldExpired(eq(contributionId), any());
        GoalEntity goal = goalRepository.findById(goalId).orElseThrow();
        goal.fail();
        goalRepository.save(goal);
        String holdId = "hld-t04-late-" + UUID.randomUUID();

        accountingHoldEventHandler.handle(holdCreated(contributionId, holdId));

        GoalContributionEntity released = goalContributionRepository.findById(contributionId).orElseThrow();
        assertThat(released.getStatus()).isEqualTo(GoalContributionStatus.RELEASED);
        assertThat(released.getHoldId()).isEqualTo(holdId);
        assertGoal(goalId, "0", "0", 0);
        assertThat(outboxEventRepository.findByAggregateIdAndEventType(contributionId, "HOLD_RELEASE_REQUESTED"))
                .singleElement().satisfies(command -> {
                    assertThat(command.getAggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION);
                    assertThat(command.getPayload())
                            .contains("\"hold_id\":\"" + holdId + "\"")
                            .contains("\"release_reason\":\"COLLECTIVE_LATE_CONTRIBUTION\"");
                });
    }

    // ---- helpers -------------------------------------------------------------------------------

    private Long newGoal() {
        Long goalId = goalRepository.save(goal()).getId();
        goalIds.add(goalId);
        return goalId;
    }

    private Long contribute(Long goalId, String studentId, long amount, String key) {
        requestKeys.add(new String[] {studentId, key});
        Long contributionId = goalContributionService.contribute(TestOrganizations.ORG_A, COURSE_ID, goalId, studentId,
                new GoalContributionRequestDto(BigDecimal.valueOf(amount), key)).contributionId();
        if (!contributionIds.contains(contributionId)) {
            contributionIds.add(contributionId);
        }
        return contributionId;
    }

    private GoalContributionStatus statusOf(Long contributionId) {
        return goalContributionRepository.findById(contributionId).orElseThrow().getStatus();
    }

    private void assertGoal(Long goalId, String committed, String confirmed, int contributors) {
        GoalEntity goal = goalRepository.findById(goalId).orElseThrow();
        assertThat(goal.getCommittedAmount()).isEqualByComparingTo(committed);
        assertThat(goal.getConfirmedAmount()).isEqualByComparingTo(confirmed);
        assertThat(goal.getContributorsCount()).isEqualTo(contributors);
    }

    private EventEnvelope<HoldEventDto> holdCreated(Long contributionId, String holdId) {
        OutboxEventEntity command = outboxEventRepository
                .findByAggregateIdAndEventType(contributionId, "HOLD_CREATE_REQUESTED").stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION.equals(row.getAggregateType()))
                .findFirst().orElseThrow();
        EventEnvelope<HoldEventDto> envelope = EventEnvelope.of("HOLD_CREATED", "tema-08-accounting-service",
                new HoldEventDto(command.getId().toString(), holdId, null, null, null, new BigDecimal("200")))
                .withOrganization(TestOrganizations.ORG_A);
        eventIds.add(envelope.eventId());
        return envelope;
    }

    private static GoalEntity goal() {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .professorId("PROF_T04_IT")
                .goalRef(UUID.randomUUID())
                .title("Meta colectiva de las respuestas integradas")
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
