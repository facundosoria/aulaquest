package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.dtos.bank.CollectivePurchaseEventDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.CourseCohortArchivedDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import ar.edu.utn.frc.tup.p4.listeners.AccountingCollectivePurchaseEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.AccountingHoldEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.CoursesEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.CoursesEventsKafkaListener;
import ar.edu.utn.frc.tup.p4.listeners.SagaEventParser;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCancelReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

/**
 * End-to-end acceptance tests for student unenrollments, hold expirations,
 * and archived courses (US-9476 / Taiga task #9550, DEC-029 D21, D24, D25):
 * <ul>
 *     <li>Baja de un aportante con meta OPEN: total decrementado y
 *         contributors_count baja.</li>
 *     <li>Baja durante SETTLING: cobro rechazado por Accounting y meta
 *         vuelve a OPEN (o FAILED si vencio).</li>
 *     <li>HOLD_RELEASED duplicado o fuera de orden: sin montos negativos.</li>
 *     <li>COURSE_COHORT_ARCHIVED: metas canceladas/descartadas sin comandos
 *         en el outbox.</li>
 *     <li>courses.events malformado -&gt; DLT sin afectar a
 *         accounting.events.</li>
 * </ul>
 */
@DisplayName("US-9476 T04 / Task #9550: tests de bajas, vencimientos y curso archivado")
@SuppressWarnings({"PMD.ExcessiveImports", "PMD.TooManyMethods", "PMD.AvoidDuplicateLiterals"})
class GoalUnenrollAndArchivedLifecycleAcceptanceTest extends GoalContributionAcceptanceSupport {

    private static final String PROFESSOR_ID = TestUsers.id("PROF_G11_T04");
    private static final String HOLD_RELEASE_REQUESTED = "HOLD_RELEASE_REQUESTED";
    private static final long INITIAL_BALANCE = 1000L;

    @Autowired
    private CoursesEventHandler coursesEventHandler;

    @Autowired
    private SagaEventParser sagaEventParser;

    @Autowired
    private AccountingHoldEventHandler accountingHoldEventHandler;

    private Long createCustomGoal(String courseId, GoalFailurePolicy failurePolicy,
                                  GoalStatus status, LocalDateTime closesAt,
                                  long target, long committed, int contributorsCount) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(courseId)
                .professorId(PROFESSOR_ID)
                .goalRef(UUID.randomUUID())
                .title("Meta colectiva lifecycle acceptance test")
                .benefitType(GoalBenefitType.EXTERNAL)
                .externalBenefitTitle("Beneficio externo")
                .targetAmount(BigDecimal.valueOf(target))
                .committedAmount(BigDecimal.valueOf(committed))
                .confirmedAmount(BigDecimal.valueOf(committed))
                .contributorsCount(contributorsCount)
                .contributionMode(GoalContributionMode.FREE)
                .onFailure(failurePolicy)
                .closesAt(closesAt)
                .status(status)
                .deleted(false)
                .build();
        Long id = goalRepository.save(goal).getId();
        goalIds.add(id);
        return id;
    }

    private GoalContributionEntity seedHeldContribution(Long goalId, String studentId,
                                                        long amount, String holdId,
                                                        String courseId) {
        mockBankBalances.setBalance(studentId, courseId, BigDecimal.valueOf(INITIAL_BALANCE));
        assertThat(mockBankBalances.tryReserve(holdId, studentId, courseId, BigDecimal.valueOf(amount)))
                .as("the bank grants the hold").isTrue();
        return goalContributionRepository.save(GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goalId)
                .studentId(studentId)
                .holdId(holdId)
                .confirmedAmount(BigDecimal.valueOf(amount))
                .pendingAmount(BigDecimal.ZERO)
                .status(GoalContributionStatus.HELD)
                .itemStatus(GoalItemDeliveryStatus.NOT_APPLICABLE)
                .build());
    }

    /**
     * Builds Accounting's rejection of the collective charge of a goal, so the
     * test delivers it through the real {@link AccountingCollectivePurchaseEventHandler}
     * routing instead of calling a service directly.
     *
     * @param goal the goal whose charge is rejected
     * @return the rejection envelope
     */
    private EventEnvelope<CollectivePurchaseEventDto> rejectionOf(GoalEntity goal) {
        return EventEnvelope.of(AccountingCollectivePurchaseEventHandler.EVENT_TYPE_REJECTED, "accounting-service",
                new CollectivePurchaseEventDto(null, goal.getGoalRef().toString(), goal.getCourseId(),
                        "HOLD_SET_MISMATCH", null, null, null)).withOrganization(TestOrganizations.ORG_A);
    }

    /**
     * Returns the hold release commands written to the outbox for one hold.
     *
     * @param holdId the hold the commands release
     * @return the matching outbox rows
     */
    private List<OutboxEventEntity> releaseCommandsFor(String holdId) {
        return outboxEventRepository.findAll().stream()
                .filter(row -> HOLD_RELEASE_REQUESTED.equals(row.getEventType()))
                .filter(row -> row.getPayload() != null && row.getPayload().contains(holdId))
                .toList();
    }

    private ResponseEntity<String> getGoalDetail(String courseId, Long goalId,
                                                 String userId, String role) {
        return client.get()
                .uri("/api/market/courses/{courseId}/goals/{goalId}", courseId, goalId)
                .header(ar.edu.utn.frc.tup.p4.configs.IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(ar.edu.utn.frc.tup.p4.configs.IdentityHeaders.USER_ID, userId)
                .header(ar.edu.utn.frc.tup.p4.configs.IdentityHeaders.ORGANIZATION_ID,
                        ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A.toString())
                .header(ar.edu.utn.frc.tup.p4.configs.IdentityHeaders.USER_ROLES, role)
                .retrieve()
                .onStatus(status -> true, (request, response) -> { })
                .toEntity(String.class);
    }

    @Test
    @DisplayName("Baja con meta OPEN: total decrementado sin su aporte y contributors_count baja")
    void unenrollStudent_onOpenGoal_shouldUpdateConfirmedTotalAndContributorsCount() {
        String courseId = "COURSE_G11_UNENROLL_OPEN";
        Long goalId = createCustomGoal(courseId, GoalFailurePolicy.REFUND, GoalStatus.OPEN,
                LocalDateTime.now().plusDays(5), 1000, 400, 2);

        String student1 = newStudent();
        String student2 = newStudent();
        String holdId1 = "hld-unenroll-1-" + UUID.randomUUID();
        String holdId2 = "hld-unenroll-2-" + UUID.randomUUID();

        GoalContributionEntity c1 = seedHeldContribution(goalId, student1, 150, holdId1, courseId);
        seedHeldContribution(goalId, student2, 250, holdId2, courseId);

        // Student 1 unenrolls: Accounting deactivates account and releases hold
        mockBankBalances.release(holdId1);
        EventEnvelope<HoldEventDto> holdReleasedEvent = new EventEnvelope<>(
                UUID.randomUUID(),
                "HOLD_RELEASED",
                1,
                Instant.now(),
                "accounting-service",
                new HoldEventDto(null, holdId1, null, "ACCOUNT_DEACTIVATED",
                        "Account deactivated", null)).withOrganization(TestOrganizations.ORG_A);

        accountingHoldEventHandler.handle(holdReleasedEvent);

        awaitStatus(c1.getId(), GoalContributionStatus.RELEASED);
        assertThat(mockBankBalances.balanceOf(student1, courseId))
                .hasValueSatisfying(bal -> assertThat(bal).isEqualByComparingTo(BigDecimal.valueOf(INITIAL_BALANCE)));

        assertGoal(goalId, 250, 250, 1);

        ResponseEntity<String> response = getGoalDetail(courseId, goalId, student2, "STUDENT");
        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(amount(response, "confirmed_amount")).isEqualByComparingTo(BigDecimal.valueOf(250));
        assertThat(json(response).path("contributors_count").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("Vencimiento con meta OPEN: total decrementado y contributors_count baja")
    void holdExpired_onOpenGoal_shouldUpdateConfirmedTotalAndContributorsCount() {
        String courseId = "COURSE_G11_EXPIRE_OPEN";
        Long goalId = createCustomGoal(courseId, GoalFailurePolicy.REFUND, GoalStatus.OPEN,
                LocalDateTime.now().plusDays(5), 1000, 300, 2);

        String student1 = newStudent();
        String student2 = newStudent();
        String holdId1 = "hld-expire-1-" + UUID.randomUUID();
        String holdId2 = "hld-expire-2-" + UUID.randomUUID();

        GoalContributionEntity c1 = seedHeldContribution(goalId, student1, 100, holdId1, courseId);
        seedHeldContribution(goalId, student2, 200, holdId2, courseId);

        // Accounting scheduler detects hold expiration without correlation id
        mockBankBalances.release(holdId1);
        EventEnvelope<HoldEventDto> holdExpiredEvent = new EventEnvelope<>(
                UUID.randomUUID(),
                "HOLD_EXPIRED",
                1,
                Instant.now(),
                "accounting-service",
                new HoldEventDto(null, holdId1, null, "HOLD_EXPIRED",
                        "Hold expired", null)).withOrganization(TestOrganizations.ORG_A);

        accountingHoldEventHandler.handle(holdExpiredEvent);

        awaitStatus(c1.getId(), GoalContributionStatus.RELEASED);
        assertGoal(goalId, 200, 200, 1);

        ResponseEntity<String> response = getGoalDetail(courseId, goalId, student2, "STUDENT");
        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(amount(response, "confirmed_amount")).isEqualByComparingTo(BigDecimal.valueOf(200));
        assertThat(json(response).path("contributors_count").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("HOLD_RELEASED sobre meta CANCELLED: marca RELEASED sin modificar montos")
    void holdReleased_onAlreadyCancelledGoal_shouldMarkContributionReleasedWithoutModifyingGoalAmounts() {
        String courseId = "COURSE_G11_CLOSED_RELEASE";
        Long goalId = createCustomGoal(courseId, GoalFailurePolicy.REFUND, GoalStatus.CANCELLED,
                LocalDateTime.now().plusDays(5), 500, 200, 1);

        String student = newStudent();
        String holdId = "hld-closed-rel-" + UUID.randomUUID();
        GoalContributionEntity c = seedHeldContribution(goalId, student, 200, holdId, courseId);

        EventEnvelope<HoldEventDto> holdReleasedEvent = new EventEnvelope<>(
                UUID.randomUUID(),
                "HOLD_RELEASED",
                1,
                Instant.now(),
                "accounting-service",
                new HoldEventDto(null, holdId, null, "ACCOUNT_DEACTIVATED", null, null))
                .withOrganization(TestOrganizations.ORG_A);

        accountingHoldEventHandler.handle(holdReleasedEvent);

        awaitStatus(c.getId(), GoalContributionStatus.RELEASED);

        // Goal amounts and cancelled status are preserved
        GoalEntity reloaded = goalRepository.findById(goalId).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(GoalStatus.CANCELLED);
        assertThat(reloaded.getConfirmedAmount()).isEqualByComparingTo(BigDecimal.valueOf(200));
        assertThat(reloaded.getContributorsCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Baja durante SETTLING (cierre futuro): cobro rechazado y meta vuelve a OPEN")
    void unenrollStudent_duringSettling_futureDeadline_chargeRejected_reopensToOpen() {
        String courseId = "COURSE_G11_SETTLE_REOPEN";
        Long goalId = createCustomGoal(courseId, GoalFailurePolicy.REFUND, GoalStatus.SETTLING,
                LocalDateTime.now().plusDays(5), 300, 300, 2);
        GoalEntity goal = goalRepository.findById(goalId).orElseThrow();

        String student1 = newStudent();
        String student2 = newStudent();
        String holdId1 = "hld-settle-reopen-1-" + UUID.randomUUID();
        String holdId2 = "hld-settle-reopen-2-" + UUID.randomUUID();

        GoalContributionEntity c1 = seedHeldContribution(goalId, student1, 100, holdId1, courseId);
        seedHeldContribution(goalId, student2, 200, holdId2, courseId);

        // Student 1 unenrolls during SETTLING
        mockBankBalances.release(holdId1);
        EventEnvelope<HoldEventDto> holdReleasedEvent = new EventEnvelope<>(
                UUID.randomUUID(),
                "HOLD_RELEASED",
                1,
                Instant.now(),
                "accounting-service",
                new HoldEventDto(null, holdId1, null, "ACCOUNT_DEACTIVATED", null, null))
                .withOrganization(TestOrganizations.ORG_A);

        accountingHoldEventHandler.handle(holdReleasedEvent);

        awaitStatus(c1.getId(), GoalContributionStatus.RELEASED);
        GoalEntity settlingGoal = goalRepository.findById(goalId).orElseThrow();
        assertThat(settlingGoal.getStatus()).isEqualTo(GoalStatus.SETTLING);
        assertThat(settlingGoal.getConfirmedAmount()).isEqualByComparingTo(BigDecimal.valueOf(200));
        assertThat(settlingGoal.getContributorsCount()).isEqualTo(1);

        // Accounting rejects collective debit due to missing hold (HOLD_SET_MISMATCH)
        deliverCollectiveAnswer(rejectionOf(goal));

        await().atMost(WAIT).untilAsserted(() -> {
            GoalEntity reloaded = goalRepository.findById(goalId).orElseThrow();
            assertThat(reloaded.getStatus()).isEqualTo(GoalStatus.OPEN);
            assertThat(reloaded.getConfirmedAmount()).isEqualByComparingTo(BigDecimal.valueOf(200));
            assertThat(reloaded.getContributorsCount()).isEqualTo(1);
        });

        ResponseEntity<String> response = getGoalDetail(courseId, goalId, student2, "STUDENT");
        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(json(response).path("status").asText()).isEqualTo("OPEN");
        assertThat(amount(response, "confirmed_amount")).isEqualByComparingTo(BigDecimal.valueOf(200));
        assertThat(json(response).path("contributors_count").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("Baja durante SETTLING (cierre vencido): cobro rechazado y meta pasa a FAILED con devolucion")
    void unenrollStudent_duringSettling_pastDeadline_chargeRejected_transitionsToFailed() {
        String courseId = "COURSE_G11_SETTLE_FAIL";
        Long goalId = createCustomGoal(courseId, GoalFailurePolicy.REFUND, GoalStatus.SETTLING,
                LocalDateTime.now().minusMinutes(5), 300, 300, 2);
        GoalEntity goal = goalRepository.findById(goalId).orElseThrow();

        String student1 = newStudent();
        String student2 = newStudent();
        String holdId1 = "hld-settle-fail-1-" + UUID.randomUUID();
        String holdId2 = "hld-settle-fail-2-" + UUID.randomUUID();

        GoalContributionEntity c1 = seedHeldContribution(goalId, student1, 100, holdId1, courseId);
        GoalContributionEntity c2 = seedHeldContribution(goalId, student2, 200, holdId2, courseId);

        mockBankBalances.release(holdId1);
        EventEnvelope<HoldEventDto> holdReleasedEvent = new EventEnvelope<>(
                UUID.randomUUID(),
                "HOLD_RELEASED",
                1,
                Instant.now(),
                "accounting-service",
                new HoldEventDto(null, holdId1, null, "ACCOUNT_DEACTIVATED", null, null))
                .withOrganization(TestOrganizations.ORG_A);

        accountingHoldEventHandler.handle(holdReleasedEvent);
        awaitStatus(c1.getId(), GoalContributionStatus.RELEASED);

        // Accounting rejects collective debit; deadline has expired -> transitions to FAILED
        deliverCollectiveAnswer(rejectionOf(goal));

        await().atMost(WAIT).untilAsserted(() -> {
            GoalEntity reloaded = goalRepository.findById(goalId).orElseThrow();
            assertThat(reloaded.getStatus()).isEqualTo(GoalStatus.FAILED);
        });

        awaitStatus(c2.getId(), GoalContributionStatus.RELEASED);
        assertThat(mockBankBalances.balanceOf(student2, courseId))
                .hasValueSatisfying(bal -> assertThat(bal).isEqualByComparingTo(BigDecimal.valueOf(INITIAL_BALANCE)));
    }

    @Test
    @DisplayName("HOLD_RELEASED duplicado o fuera de orden: sin montos negativos")
    void duplicateOrOutOfOrderHoldReleased_neverResultsInNegativeAmounts() {
        String courseId = "COURSE_G11_DUP_HOLD";
        Long goalId = createCustomGoal(courseId, GoalFailurePolicy.REFUND, GoalStatus.OPEN,
                LocalDateTime.now().plusDays(5), 500, 100, 1);

        String student1 = newStudent();
        String holdId1 = "hld-dup-1-" + UUID.randomUUID();
        GoalContributionEntity c1 = seedHeldContribution(goalId, student1, 100, holdId1, courseId);

        // First release
        EventEnvelope<HoldEventDto> env1 = new EventEnvelope<>(
                UUID.randomUUID(),
                "HOLD_RELEASED",
                1,
                Instant.now(),
                "accounting-service",
                new HoldEventDto(null, holdId1, null, "ACCOUNT_DEACTIVATED", null, null))
                .withOrganization(TestOrganizations.ORG_A);
        accountingHoldEventHandler.handle(env1);

        awaitStatus(c1.getId(), GoalContributionStatus.RELEASED);
        assertGoal(goalId, 0, 0, 0);

        // Duplicate release: should be ignored idempotently, never negative
        EventEnvelope<HoldEventDto> env2 = new EventEnvelope<>(
                UUID.randomUUID(),
                "HOLD_RELEASED",
                1,
                Instant.now(),
                "accounting-service",
                new HoldEventDto(null, holdId1, null, "ACCOUNT_DEACTIVATED", null, null))
                .withOrganization(TestOrganizations.ORG_A);
        accountingHoldEventHandler.handle(env2);

        // Out of order release for unknown/expired hold: an event that carries its organization is
        // acked with no effects (a legacy one would be retried and dead-lettered)
        EventEnvelope<HoldEventDto> env3 = new EventEnvelope<>(
                UUID.randomUUID(),
                "HOLD_RELEASED",
                1,
                Instant.now(),
                "accounting-service",
                new HoldEventDto(null, "hld-unknown-expire", null, "HOLD_EXPIRED", null, null))
                .withOrganization(TestOrganizations.ORG_A);
        accountingHoldEventHandler.handle(env3);

        GoalEntity goal = goalRepository.findById(goalId).orElseThrow();
        assertThat(goal.getConfirmedAmount()).isGreaterThanOrEqualTo(BigDecimal.ZERO);
        assertThat(goal.getCommittedAmount()).isGreaterThanOrEqualTo(BigDecimal.ZERO);
        assertThat(goal.getContributorsCount()).isGreaterThanOrEqualTo(0);
        assertThat(goal.getConfirmedAmount()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(goal.getContributorsCount()).isEqualTo(0);
    }

    @Test
    @DisplayName("COURSE_COHORT_ARCHIVED: metas canceladas y una liberación por aporte retenido (issue #357)")
    void courseCohortArchived_cancelsGoalsAndReleasesHeldContributionsOnce() {
        UUID cohortUuid = UUID.randomUUID();
        String courseId = cohortUuid.toString();

        Long gDraft = createCustomGoal(courseId, GoalFailurePolicy.REFUND, GoalStatus.DRAFT,
                LocalDateTime.now().plusDays(5), 500, 0, 0);
        Long gOpen = createCustomGoal(courseId, GoalFailurePolicy.REFUND, GoalStatus.OPEN,
                LocalDateTime.now().plusDays(5), 500, 100, 1);
        Long gSettling = createCustomGoal(courseId, GoalFailurePolicy.REFUND, GoalStatus.SETTLING,
                LocalDateTime.now().plusDays(5), 500, 500, 2);
        Long gForfeiting = createCustomGoal(courseId, GoalFailurePolicy.FORFEIT, GoalStatus.FORFEITING,
                LocalDateTime.now().minusMinutes(5), 500, 200, 1);

        String student = newStudent();
        String openHoldId = "hld-arch-open-" + UUID.randomUUID();
        seedHeldContribution(gOpen, student, 100, openHoldId, courseId);

        CourseCohortArchivedDto payload = new CourseCohortArchivedDto(cohortUuid, UUID.randomUUID(), Instant.now());
        EventEnvelope<CourseCohortArchivedDto> envelope = new EventEnvelope<>(
                UUID.randomUUID(),
                CoursesEventHandler.EVENT_TYPE_COURSE_COHORT_ARCHIVED,
                1,
                Instant.now(),
                "course-service",
                payload).withOrganization(TestOrganizations.ORG_A);

        coursesEventHandler.handle(envelope);

        // Verify states
        assertThat(goalRepository.findById(gDraft).orElseThrow().getDeleted()).isTrue();
        assertThat(goalRepository.findById(gOpen).orElseThrow().getStatus()).isEqualTo(GoalStatus.CANCELLED);
        assertThat(goalRepository.findById(gSettling).orElseThrow().getCancelPending()).isTrue();
        assertThat(goalRepository.findById(gForfeiting).orElseThrow().getCancelPending()).isTrue();

        // The held contribution of the OPEN goal is released once, in the same transaction:
        // Accounting keeps the cohort pending until its holds are released (issue #357)
        List<OutboxEventEntity> releases = releaseCommandsFor(openHoldId);
        assertThat(releases).hasSize(1);
        assertThat(releases.get(0).getPayload()).contains("COLLECTIVE_CANCELLED");

        // A redelivered archive event is deduplicated: no second release
        coursesEventHandler.handle(envelope);
        assertThat(releaseCommandsFor(openHoldId)).hasSize(1);

        // The OPEN goal is notified as cancelled by the archived course
        verify(goalNotificationPublisher).goalCancelled(argThat(g -> gOpen.equals(g.getId())),
                eq(GoalCancelReason.COURSE_ARCHIVED));

        // Subsequent charge rejections, routed by the real Accounting handler, apply CANCELLED
        // to the SETTLING goal (no retry, no reopen) and to the FORFEITING goal
        deliverCollectiveAnswer(rejectionOf(goalRepository.findById(gSettling).orElseThrow()));
        deliverCollectiveAnswer(rejectionOf(goalRepository.findById(gForfeiting).orElseThrow()));
        assertThat(goalRepository.findById(gSettling).orElseThrow().getStatus()).isEqualTo(GoalStatus.CANCELLED);
        assertThat(goalRepository.findById(gForfeiting).orElseThrow().getStatus()).isEqualTo(GoalStatus.CANCELLED);
        verify(goalNotificationPublisher).goalCancelled(argThat(g -> gSettling.equals(g.getId())),
                eq(GoalCancelReason.COURSE_ARCHIVED));
        verify(goalNotificationPublisher).goalCancelled(argThat(g -> gForfeiting.equals(g.getId())),
                eq(GoalCancelReason.COURSE_ARCHIVED));
    }

    @Test
    @DisplayName("courses.events malformado -> MalformedEventException sin afectar a accounting.events")
    void malformedCoursesEvent_throwsException_withoutAffectingAccountingEvents() {
        String malformedJson = "{invalid json string for courses topic";
        CoursesEventsKafkaListener listener = new CoursesEventsKafkaListener(
                sagaEventParser, coursesEventHandler);

        assertThatThrownBy(() -> listener.onMessage(malformedJson))
                .isInstanceOf(MalformedEventException.class);

        // Accounting listener is completely independent and processes events normally
        String student = newStudent();
        String holdId = "hld-indep-" + UUID.randomUUID();
        String courseId = "COURSE_G11_INDEP";
        Long goalId = createCustomGoal(courseId, GoalFailurePolicy.REFUND, GoalStatus.OPEN,
                LocalDateTime.now().plusDays(5), 500, 100, 1);
        GoalContributionEntity c = seedHeldContribution(goalId, student, 100, holdId, courseId);

        EventEnvelope<HoldEventDto> legitimateAccountingEvent = new EventEnvelope<>(
                UUID.randomUUID(),
                "HOLD_RELEASED",
                1,
                Instant.now(),
                "accounting-service",
                new HoldEventDto(null, holdId, null, "ACCOUNT_DEACTIVATED", null, null))
                .withOrganization(TestOrganizations.ORG_A);

        accountingHoldEventHandler.handle(legitimateAccountingEvent);

        awaitStatus(c.getId(), GoalContributionStatus.RELEASED);
        assertGoal(goalId, 0, 0, 0);
    }
}
