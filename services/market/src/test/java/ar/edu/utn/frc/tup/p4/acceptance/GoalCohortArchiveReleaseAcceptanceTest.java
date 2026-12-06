package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.impl.OutboxBankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.CollectivePurchaseEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.CourseCohortArchivedDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import ar.edu.utn.frc.tup.p4.listeners.AccountingCollectivePurchaseEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.CoursesEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * End-to-end tests of the hold releases of the goals an archived cohort
 * cancels (issue #357, step 1): the real archive handler, goal closure
 * service, outbox and mock bank. Accounting cannot finish archiving a cohort
 * while it holds coins of its goals, so every held contribution must be
 * released exactly once, and nothing outside the cohort may be touched.
 */
@DisplayName("Issue #357: an archived cohort releases the holds of the goals it cancels")
@SuppressWarnings({"PMD.TooManyMethods", "PMD.AvoidDuplicateLiterals"})
class GoalCohortArchiveReleaseAcceptanceTest extends GoalContributionAcceptanceSupport {

    private static final long INITIAL_BALANCE = 1000L;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private CoursesEventHandler coursesEventHandler;

    @Test
    @DisplayName("every held contribution of every open goal is released once and the bank frees the coins")
    void archive_releasesEveryHeldContributionOfEveryOpenGoal() {
        UUID cohort = UUID.randomUUID();
        String courseId = cohort.toString();
        Long first = goal(courseId, GoalStatus.OPEN, GoalFailurePolicy.REFUND);
        Long second = goal(courseId, GoalStatus.OPEN, GoalFailurePolicy.FORFEIT);
        String studentA = newStudent();
        String studentB = newStudent();
        GoalContributionEntity a1 = held(first, studentA, 100, courseId);
        GoalContributionEntity b1 = held(first, studentB, 50, courseId);
        GoalContributionEntity a2 = held(second, studentA, 70, courseId);

        archive(cohort, TestOrganizations.ORG_A, UUID.randomUUID());

        assertThat(statusOf(first)).isEqualTo(GoalStatus.CANCELLED);
        assertThat(statusOf(second)).isEqualTo(GoalStatus.CANCELLED);
        for (GoalContributionEntity contribution : List.of(a1, b1, a2)) {
            List<OutboxEventEntity> releases = releasesOf(contribution);
            assertThat(releases).as("releases of %s", contribution.getHoldId()).hasSize(1);
            JsonNode payload = payloadOf(releases.get(0));
            assertThat(payload.path("hold_id").asText()).isEqualTo(contribution.getHoldId());
            assertThat(payload.path("release_reason").asText()).isEqualTo("COLLECTIVE_CANCELLED");
            awaitStatus(contribution.getId(), GoalContributionStatus.RELEASED);
            assertThat(mockBankBalances.amountOf(contribution.getHoldId())).isEmpty();
        }
        // The coins are back: student A had two holds on the same course, student B one
        await().atMost(WAIT).untilAsserted(() -> {
            assertThat(mockBankBalances.balanceOf(studentA, courseId)).hasValueSatisfying(
                    balance -> assertThat(balance).isEqualByComparingTo(BigDecimal.valueOf(INITIAL_BALANCE)));
            assertThat(mockBankBalances.balanceOf(studentB, courseId)).hasValueSatisfying(
                    balance -> assertThat(balance).isEqualByComparingTo(BigDecimal.valueOf(INITIAL_BALANCE)));
        });
    }

    @Test
    @DisplayName("each release is keyed by the goal's collective key and routed as its contribution")
    void archive_routesEachReleaseAsItsContribution() {
        UUID cohort = UUID.randomUUID();
        String courseId = cohort.toString();
        Long goalId = goal(courseId, GoalStatus.OPEN, GoalFailurePolicy.REFUND);
        GoalContributionEntity contribution = held(goalId, newStudent(), 100, courseId);

        archive(cohort, TestOrganizations.ORG_A, UUID.randomUUID());

        OutboxEventEntity release = releasesOf(contribution).get(0);
        assertThat(release.getAggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION);
        assertThat(release.getAggregateId()).isEqualTo(contribution.getId());
        assertThat(release.getMessageKey()).isEqualTo(collectiveKeyOf(goalId));
        assertThat(release.getOrganizationId()).isEqualTo(TestOrganizations.ORG_A);
    }

    @Test
    @DisplayName("an open goal without contributions is cancelled without any release command")
    void archive_cancelsAnEmptyOpenGoalWithoutCommands() {
        UUID cohort = UUID.randomUUID();
        String courseId = cohort.toString();
        Long goalId = goal(courseId, GoalStatus.OPEN, GoalFailurePolicy.REFUND);

        archive(cohort, TestOrganizations.ORG_A, UUID.randomUUID());

        assertThat(statusOf(goalId)).isEqualTo(GoalStatus.CANCELLED);
        assertThat(goalCommandsOf(goalId, OutboxBankHoldClient.EVENT_TYPE_RELEASE)).isEmpty();
        assertThat(goalCommandsOf(goalId, OutboxBankHoldClient.EVENT_TYPE_COLLECTIVE_CONFIRM)).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = GoalContributionStatus.class, names = {"RELEASED", "REJECTED", "CHARGED"})
    @DisplayName("contributions that are no longer held are not released again")
    void archive_skipsContributionsThatAreNotHeld(GoalContributionStatus status) {
        UUID cohort = UUID.randomUUID();
        String courseId = cohort.toString();
        Long goalId = goal(courseId, GoalStatus.OPEN, GoalFailurePolicy.REFUND);
        GoalContributionEntity notHeld = contribution(goalId, newStudent(), 100, "hld-357-" + UUID.randomUUID(),
                status);
        GoalContributionEntity stillHeld = held(goalId, newStudent(), 40, courseId);

        archive(cohort, TestOrganizations.ORG_A, UUID.randomUUID());

        assertThat(releasesOf(notHeld)).isEmpty();
        assertThat(releasesOf(stillHeld)).hasSize(1);
    }

    @Test
    @DisplayName("an archive from another organization is rejected and leaves the goal and its holds alone")
    void archive_fromAnotherOrganizationIsRejectedAndTouchesNothing() {
        UUID cohort = UUID.randomUUID();
        String courseId = cohort.toString();
        Long goalId = goal(courseId, GoalStatus.OPEN, GoalFailurePolicy.REFUND);
        GoalContributionEntity contribution = held(goalId, newStudent(), 100, courseId);

        assertThatThrownBy(() -> archive(cohort, TestOrganizations.ORG_B, UUID.randomUUID()))
                .isInstanceOf(MalformedEventException.class);

        assertThat(statusOf(goalId)).isEqualTo(GoalStatus.OPEN);
        assertThat(releasesOf(contribution)).isEmpty();
        assertThat(mockBankBalances.amountOf(contribution.getHoldId())).isPresent();
    }

    @Test
    @DisplayName("archiving another cohort leaves this cohort's goals and holds alone")
    void archive_ofAnotherCohortTouchesNothing() {
        UUID cohort = UUID.randomUUID();
        String courseId = cohort.toString();
        Long goalId = goal(courseId, GoalStatus.OPEN, GoalFailurePolicy.REFUND);
        GoalContributionEntity contribution = held(goalId, newStudent(), 100, courseId);

        archive(UUID.randomUUID(), TestOrganizations.ORG_A, UUID.randomUUID());

        assertThat(statusOf(goalId)).isEqualTo(GoalStatus.OPEN);
        assertThat(releasesOf(contribution)).isEmpty();
    }

    @Test
    @DisplayName("a second archive event with another id finds the goal cancelled and releases nothing more")
    void archive_againWithANewEventIdReleasesNothingMore() {
        UUID cohort = UUID.randomUUID();
        String courseId = cohort.toString();
        Long goalId = goal(courseId, GoalStatus.OPEN, GoalFailurePolicy.REFUND);
        GoalContributionEntity contribution = held(goalId, newStudent(), 100, courseId);

        archive(cohort, TestOrganizations.ORG_A, UUID.randomUUID());
        awaitStatus(contribution.getId(), GoalContributionStatus.RELEASED);
        archive(cohort, TestOrganizations.ORG_A, UUID.randomUUID());

        assertThat(releasesOf(contribution)).hasSize(1);
    }

    @ParameterizedTest
    @EnumSource(value = GoalStatus.class, names = {"SETTLING", "FORFEITING"})
    @DisplayName("a settling goal keeps its holds until Accounting rejects the charge, then releases them all")
    void archive_ofASettlingGoalReleasesOnlyAfterTheChargeIsRejected(GoalStatus settling) {
        UUID cohort = UUID.randomUUID();
        String courseId = cohort.toString();
        GoalFailurePolicy policy = settling == GoalStatus.FORFEITING ? GoalFailurePolicy.FORFEIT
                : GoalFailurePolicy.REFUND;
        Long goalId = goal(courseId, settling, policy);
        GoalContributionEntity first = held(goalId, newStudent(), 100, courseId);
        GoalContributionEntity second = held(goalId, newStudent(), 60, courseId);

        archive(cohort, TestOrganizations.ORG_A, UUID.randomUUID());

        // The charge is already in Accounting's hands: the archive only marks the goal
        GoalEntity marked = goalRepository.findById(goalId).orElseThrow();
        assertThat(marked.getStatus()).isEqualTo(settling);
        assertThat(marked.getCancelPending()).isTrue();
        assertThat(releasesOf(first)).isEmpty();
        assertThat(releasesOf(second)).isEmpty();

        int confirmsBefore = goalCommandsOf(goalId, OutboxBankHoldClient.EVENT_TYPE_COLLECTIVE_CONFIRM).size();
        deliverCollectiveAnswer(rejectionOf(marked));

        assertThat(statusOf(goalId)).isEqualTo(GoalStatus.CANCELLED);
        for (GoalContributionEntity contribution : List.of(first, second)) {
            List<OutboxEventEntity> releases = releasesOf(contribution);
            assertThat(releases).hasSize(1);
            assertThat(payloadOf(releases.get(0)).path("release_reason").asText()).isEqualTo("COLLECTIVE_CANCELLED");
            awaitStatus(contribution.getId(), GoalContributionStatus.RELEASED);
        }
        // No new charge is dispatched for a goal the archive cancelled
        assertThat(goalCommandsOf(goalId, OutboxBankHoldClient.EVENT_TYPE_COLLECTIVE_CONFIRM))
                .hasSize(confirmsBefore);
    }

    @Test
    @DisplayName("a redelivered charge rejection after the archive releases nothing more")
    void archive_redeliveredRejectionReleasesNothingMore() {
        UUID cohort = UUID.randomUUID();
        String courseId = cohort.toString();
        Long goalId = goal(courseId, GoalStatus.FORFEITING, GoalFailurePolicy.FORFEIT);
        GoalContributionEntity contribution = held(goalId, newStudent(), 100, courseId);
        archive(cohort, TestOrganizations.ORG_A, UUID.randomUUID());
        EventEnvelope<CollectivePurchaseEventDto> rejection =
                rejectionOf(goalRepository.findById(goalId).orElseThrow());

        deliverCollectiveAnswer(rejection);
        awaitStatus(contribution.getId(), GoalContributionStatus.RELEASED);
        deliverCollectiveAnswer(rejection);

        assertThat(statusOf(goalId)).isEqualTo(GoalStatus.CANCELLED);
        assertThat(releasesOf(contribution)).hasSize(1);
    }

    @Test
    @DisplayName("a draft goal is discarded and never touches the bank")
    void archive_discardsADraftGoalWithoutCommands() {
        UUID cohort = UUID.randomUUID();
        String courseId = cohort.toString();
        Long goalId = goal(courseId, GoalStatus.DRAFT, GoalFailurePolicy.REFUND);

        archive(cohort, TestOrganizations.ORG_A, UUID.randomUUID());

        GoalEntity discarded = goalRepository.findById(goalId).orElseThrow();
        assertThat(discarded.getDeleted()).isTrue();
        assertThat(discarded.getStatus()).isEqualTo(GoalStatus.DRAFT);
        assertThat(goalCommandsOf(goalId, OutboxBankHoldClient.EVENT_TYPE_COLLECTIVE_CONFIRM)).isEmpty();
    }

    private void archive(UUID cohort, UUID organizationId, UUID eventId) {
        CourseCohortArchivedDto payload = new CourseCohortArchivedDto(cohort, UUID.randomUUID(), Instant.now());
        coursesEventHandler.handle(new EventEnvelope<>(eventId, CoursesEventHandler.EVENT_TYPE_COURSE_COHORT_ARCHIVED,
                1, Instant.now(), "course-service", payload).withOrganization(organizationId));
    }

    private Long goal(String courseId, GoalStatus status, GoalFailurePolicy policy) {
        LocalDateTime closesAt = status == GoalStatus.FORFEITING
                ? LocalDateTime.now().minusMinutes(5) : LocalDateTime.now().plusDays(5);
        Long goalId = goalRepository.save(GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(courseId)
                .professorId(PROFESSOR_ID)
                .goalRef(UUID.randomUUID())
                .title("Meta colectiva archivada (issue #357)")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefitTitle("Beneficio externo")
                .targetAmount(BigDecimal.valueOf(500))
                .committedAmount(BigDecimal.ZERO)
                .confirmedAmount(BigDecimal.ZERO)
                .contributorsCount(0)
                .contributionMode(GoalContributionMode.FREE)
                .onFailure(policy)
                .closesAt(closesAt)
                .status(status)
                .deleted(false)
                .build()).getId();
        goalIds.add(goalId);
        return goalId;
    }

    private GoalContributionEntity held(Long goalId, String studentId, long amount, String courseId) {
        String holdId = "hld-357-" + UUID.randomUUID();
        if (mockBankBalances.balanceOf(studentId, courseId).isEmpty()) {
            mockBankBalances.setBalance(studentId, courseId, BigDecimal.valueOf(INITIAL_BALANCE));
        }
        assertThat(mockBankBalances.tryReserve(holdId, studentId, courseId, BigDecimal.valueOf(amount)))
                .as("the bank grants the hold").isTrue();
        return contribution(goalId, studentId, amount, holdId, GoalContributionStatus.HELD);
    }

    private GoalContributionEntity contribution(Long goalId, String studentId, long amount, String holdId,
            GoalContributionStatus status) {
        return goalContributionRepository.save(GoalContributionEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .goalId(goalId)
                .studentId(studentId)
                .holdId(holdId)
                .confirmedAmount(BigDecimal.valueOf(amount))
                .pendingAmount(BigDecimal.ZERO)
                .status(status)
                .itemStatus(GoalItemDeliveryStatus.NOT_APPLICABLE)
                .build());
    }

    private EventEnvelope<CollectivePurchaseEventDto> rejectionOf(GoalEntity goal) {
        return EventEnvelope.of(AccountingCollectivePurchaseEventHandler.EVENT_TYPE_REJECTED, "accounting-service",
                new CollectivePurchaseEventDto(null, goal.getGoalRef().toString(), goal.getCourseId(),
                        "HOLD_SET_MISMATCH", null, null, null)).withOrganization(TestOrganizations.ORG_A);
    }

    private GoalStatus statusOf(Long goalId) {
        return goalRepository.findById(goalId).orElseThrow().getStatus();
    }

    private List<OutboxEventEntity> releasesOf(GoalContributionEntity contribution) {
        return commandsOf(contribution.getId(), OutboxBankHoldClient.EVENT_TYPE_RELEASE);
    }

    private static JsonNode payloadOf(OutboxEventEntity row) {
        return JSON.readTree(row.getPayload()).path("payload");
    }
}
