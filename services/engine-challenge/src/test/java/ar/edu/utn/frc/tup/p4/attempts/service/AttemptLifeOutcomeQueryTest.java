package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptLifeOutcomeResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptLifeOutcomePendingReason;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptLifeOutcomeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptReversalStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ResultsVisibility;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptOwnershipException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLifeOutcomeReconciliationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationConfirmationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultPropagationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptReversalEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLifeOutcomeReconciliationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultPropagationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptReversalRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Unit tests for authoritative per-attempt life outcome resolution. */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class AttemptLifeOutcomeQueryTest {

    private static final Instant NOW = Instant.parse("2026-10-10T15:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID VERSION_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID PROFESSOR_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final UUID CLOSURE_ID = UUID.randomUUID();

    @Mock
    private AttemptRepository attempts;
    @Mock
    private ChallengeRepository challenges;
    @Mock
    private ChallengeVersionRepository versions;
    @Mock
    private CourseAccessClient courseAccess;
    @Mock
    private OutboxEventRepository outboxEvents;
    @Mock
    private AttemptLiquidationConfirmationRepository confirmations;
    @Mock
    private AttemptGradeRevisionRepository revisions;
    @Mock
    private AttemptResultPropagationRepository propagations;
    @Mock
    private AttemptReversalRepository reversals;
    @Mock
    private AttemptLifeOutcomeReconciliationRepository reconciliations;

    private AttemptLifeOutcomeQuery query;
    private AttemptEntity attempt;
    private ChallengeVersionEntity version;

    @BeforeEach
    void setUp() {
        AttemptReadAccess readAccess = new AttemptReadAccess(
                attempts, challenges, versions, courseAccess, FIXED_CLOCK);
        query = new AttemptLifeOutcomeQuery(
                readAccess, outboxEvents, confirmations, revisions, propagations, reversals, reconciliations);
        attempt = AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .category(ChallengeCategory.NORMAL)
                .status(AttemptStatus.COMPLETED)
                .build();
        version = ChallengeVersionEntity.builder()
                .id(VERSION_ID)
                .challengeId(CHALLENGE_ID)
                .resultsVisibility(ResultsVisibility.ON_CORRECTION)
                .build();
        lenient().when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        lenient().when(challenges.existsById(CHALLENGE_ID)).thenReturn(true);
        lenient().when(versions.findById(VERSION_ID)).thenReturn(Optional.of(version));
        lenient().when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of());
        lenient().when(reversals.findByAttemptIdIn(List.of(ATTEMPT_ID))).thenReturn(List.of());
    }

    @Test
    @DisplayName("Unknown attempt throws AttemptNotFoundException")
    void unknownAttemptThrowsNotFound() {
        UUID unknown = UUID.randomUUID();
        when(attempts.findById(unknown)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> query.query(
                unknown, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    @DisplayName("Attempt from another organization throws AttemptNotFoundException")
    void anotherOrganizationThrowsNotFound() {
        assertThatThrownBy(() -> query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.OTHER, true, false))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    @DisplayName("Missing challenge throws AttemptNotFoundException")
    void missingChallengeThrowsNotFound() {
        when(challenges.existsById(CHALLENGE_ID)).thenReturn(false);

        assertThatThrownBy(() -> query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    @DisplayName("Student querying another student's attempt throws AttemptOwnershipException")
    void otherStudentThrowsOwnershipException() {
        assertThatThrownBy(() -> query.query(
                ATTEMPT_ID, UUID.randomUUID(), TestOrganizations.TEST_ORGANIZATION, true, false))
                .isInstanceOf(AttemptOwnershipException.class);
    }

    @Test
    @DisplayName("Unassigned professor throws CourseAccessDeniedException")
    void unassignedProfessorThrowsAccessDenied() {
        when(courseAccess.belongsToProfessor(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(false);

        assertThatThrownBy(() -> query.query(
                ATTEMPT_ID, PROFESSOR_ID, TestOrganizations.TEST_ORGANIZATION, false, true))
                .isInstanceOf(CourseAccessDeniedException.class);
    }

    @Test
    @DisplayName("Open attempts return PENDING with null result_revision and a stable pending reason")
    void openAttemptsReturnPendingWithNullRevision() {
        for (AttemptStatus openStatus : List.of(
                AttemptStatus.PROVISIONING,
                AttemptStatus.STARTED,
                AttemptStatus.SUBMITTED,
                AttemptStatus.EVALUATING)) {
            attempt.setStatus(openStatus);

            AttemptLifeOutcomeResponse response = query.query(
                    ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

            assertThat(response.attemptId()).isEqualTo(ATTEMPT_ID);
            assertThat(response.status()).isEqualTo(AttemptLifeOutcomeStatus.PENDING);
            assertThat(response.pendingReason()).isEqualTo(AttemptLifeOutcomePendingReason.NOT_SETTLED);
            assertThat(response.lifeDelta()).isNull();
            assertThat(response.reason()).isNull();
            assertThat(response.resultRevision()).isNull();
            assertThat(response.confirmedAt()).isNull();
        }
    }

    @Test
    @DisplayName("A PENDING_MANUAL attempt reports AWAITING_MANUAL_CORRECTION to every caller")
    void pendingManualAttemptReportsAwaitingManualCorrection() {
        attempt.setStatus(AttemptStatus.PENDING_MANUAL);

        AttemptLifeOutcomeResponse studentResponse = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
        when(courseAccess.belongsToProfessor(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(true);
        AttemptLifeOutcomeResponse professorResponse = query.query(
                ATTEMPT_ID, PROFESSOR_ID, TestOrganizations.TEST_ORGANIZATION, false, true);

        assertThat(studentResponse.status()).isEqualTo(AttemptLifeOutcomeStatus.PENDING);
        assertThat(studentResponse.pendingReason())
                .isEqualTo(AttemptLifeOutcomePendingReason.AWAITING_MANUAL_CORRECTION);
        assertThat(studentResponse.resultRevision()).isNull();
        assertThat(professorResponse.status()).isEqualTo(AttemptLifeOutcomeStatus.PENDING);
        assertThat(professorResponse.pendingReason())
                .isEqualTo(AttemptLifeOutcomePendingReason.AWAITING_MANUAL_CORRECTION);
        assertThat(professorResponse.resultRevision()).isNull();
    }

    @Test
    @DisplayName("Never infers zero from local life_at_stake, subtract_live or rewards_suppressed flags without confirmation")
    void neverInfersZeroFromLocalFlagsWithoutAccountingConfirmation() {
        stubActiveClosure(ChallengeEventTypes.CHALLENGE_COMPLETED);
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(CLOSURE_ID)).thenReturn(List.of());

        AttemptLifeOutcomeResponse response = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertThat(response.status()).isEqualTo(AttemptLifeOutcomeStatus.PENDING);
        assertThat(response.pendingReason()).isNull();
        assertThat(response.lifeDelta()).isNull();
        assertThat(response.reason()).isNull();
        assertThat(response.resultRevision()).isEqualTo(1);
        assertThat(response.confirmedAt()).isNull();
    }

    @Test
    @DisplayName("Legacy LIQUIDATION_APPLIED without life_delta is UNVERIFIED instead of inferring zero")
    void legacyConfirmationWithoutLifeDeltaIsUnverified() {
        stubActiveClosure(ChallengeEventTypes.CHALLENGE_COMPLETED);
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(CLOSURE_ID))
                .thenReturn(List.of(new AttemptLiquidationConfirmationEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, NOW.minusSeconds(30))));

        AttemptLifeOutcomeResponse response = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertThat(response.status()).isEqualTo(AttemptLifeOutcomeStatus.UNVERIFIED);
        assertThat(response.lifeDelta()).isNull();
        assertThat(response.reason()).isNull();
        assertThat(response.resultRevision()).isEqualTo(1);
        assertThat(response.confirmedAt()).isNull();
    }

    @Test
    @DisplayName("A confirmation without life data recorded by the current release stays PENDING, not UNVERIFIED")
    void currentReleaseConfirmationWithoutLifeDataIsPending() {
        stubActiveClosure(ChallengeEventTypes.CHALLENGE_COMPLETED);
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(CLOSURE_ID))
                .thenReturn(List.of(AttemptLiquidationConfirmationEntity.builder()
                        .eventId(UUID.randomUUID())
                        .closureEventId(CLOSURE_ID)
                        .attemptId(ATTEMPT_ID)
                        .receivedAt(NOW.minusSeconds(30))
                        .recordedWithLifeContract(true)
                        .build()));

        AttemptLifeOutcomeResponse response = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertThat(response.status()).isEqualTo(AttemptLifeOutcomeStatus.PENDING);
        assertThat(response.resultRevision()).isEqualTo(1);
    }

    @Test
    @DisplayName("Confirmed negative life_delta on initial closure returns CONFIRMED_LOSS")
    void confirmedNegativeLifeDeltaReturnsConfirmedLoss() {
        Instant confirmedAt = NOW.minusSeconds(15);
        stubActiveClosure(ChallengeEventTypes.CHALLENGE_COMPLETED);
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(CLOSURE_ID))
                .thenReturn(List.of(new AttemptLiquidationConfirmationEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, confirmedAt, -1, "LIFE_CONSUMED", 1)));

        AttemptLifeOutcomeResponse response = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertThat(response.status()).isEqualTo(AttemptLifeOutcomeStatus.CONFIRMED_LOSS);
        assertThat(response.lifeDelta()).isEqualTo(-1);
        assertThat(response.reason()).isEqualTo("LIFE_CONSUMED");
        assertThat(response.resultRevision()).isEqualTo(1);
        assertThat(response.confirmedAt()).isEqualTo(confirmedAt);
    }

    @Test
    @DisplayName("Confirmed zero life_delta (shield protection or pass) returns CONFIRMED_NO_LOSS")
    void confirmedZeroLifeDeltaReturnsConfirmedNoLoss() {
        Instant confirmedAt = NOW.minusSeconds(12);
        stubActiveClosure(ChallengeEventTypes.CHALLENGE_COMPLETED);
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(CLOSURE_ID))
                .thenReturn(List.of(new AttemptLiquidationConfirmationEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, confirmedAt, 0, "SHIELD_PROTECTED", 1)));

        AttemptLifeOutcomeResponse response = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertThat(response.status()).isEqualTo(AttemptLifeOutcomeStatus.CONFIRMED_NO_LOSS);
        assertThat(response.lifeDelta()).isZero();
        assertThat(response.reason()).isEqualTo("SHIELD_PROTECTED");
        assertThat(response.resultRevision()).isEqualTo(1);
        assertThat(response.confirmedAt()).isEqualTo(confirmedAt);
    }

    @Test
    @DisplayName("Confirmed positive life_delta (+1 life recovery) returns CONFIRMED_NO_LOSS")
    void confirmedPositiveRecoveryLifeDeltaReturnsConfirmedNoLoss() {
        Instant confirmedAt = NOW.minusSeconds(10);
        attempt.setCategory(ChallengeCategory.RECOVERY);
        stubActiveClosure(ChallengeEventTypes.CHALLENGE_COMPLETED);
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(CLOSURE_ID))
                .thenReturn(List.of(new AttemptLiquidationConfirmationEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, confirmedAt, 1, "LIFE_RECOVERED", 1)));

        AttemptLifeOutcomeResponse response = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertThat(response.status()).isEqualTo(AttemptLifeOutcomeStatus.CONFIRMED_NO_LOSS);
        assertThat(response.lifeDelta()).isEqualTo(1);
        assertThat(response.reason()).isEqualTo("LIFE_RECOVERED");
        assertThat(response.resultRevision()).isEqualTo(1);
        assertThat(response.confirmedAt()).isEqualTo(confirmedAt);
    }

    @Test
    @DisplayName("Rectified attempt ignores stale revision-1 confirmation while revision 2 is unconfirmed")
    void rectifiedAttemptIgnoresStaleRevisionOneConfirmation() {
        stubActiveClosure(ChallengeEventTypes.CHALLENGE_COMPLETED);
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(CLOSURE_ID))
                .thenReturn(List.of(new AttemptLiquidationConfirmationEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, NOW.minusSeconds(60), -1, "LIFE_CONSUMED", 1)));
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of(appliedRevision(2)));
        when(propagations.findByAttemptIdOrderByResultRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of(AttemptResultPropagationEntity.builder()
                        .attemptId(ATTEMPT_ID)
                        .closureEventId(CLOSURE_ID)
                        .resultRevision(2)
                        .status(AttemptResultPropagationEntity.RELEASED)
                        .build()));

        AttemptLifeOutcomeResponse response = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertThat(response.status()).isEqualTo(AttemptLifeOutcomeStatus.PENDING);
        assertThat(response.lifeDelta()).isNull();
        assertThat(response.reason()).isNull();
        assertThat(response.resultRevision()).isEqualTo(2);
        assertThat(response.confirmedAt()).isNull();
    }

    @Test
    @DisplayName("Legacy confirmation later rectified and answered by Accounting is UNVERIFIED, not PENDING")
    void legacyConfirmationWithAnsweredRectificationIsUnverified() {
        stubActiveClosure(ChallengeEventTypes.CHALLENGE_COMPLETED);
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(CLOSURE_ID))
                .thenReturn(List.of(new AttemptLiquidationConfirmationEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, NOW.minusSeconds(60))));
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of(appliedRevision(2)));
        when(propagations.findByAttemptIdOrderByResultRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of(AttemptResultPropagationEntity.builder()
                        .attemptId(ATTEMPT_ID)
                        .closureEventId(CLOSURE_ID)
                        .resultRevision(2)
                        .status(AttemptResultPropagationEntity.ADJUSTED)
                        .build()));

        AttemptLifeOutcomeResponse response = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertThat(response.status()).isEqualTo(AttemptLifeOutcomeStatus.UNVERIFIED);
        assertThat(response.lifeDelta()).isNull();
        assertThat(response.resultRevision()).isEqualTo(2);
    }

    @Test
    @DisplayName("Legacy confirmation with a rectification still in flight remains PENDING")
    void legacyConfirmationWithRectificationInFlightRemainsPending() {
        stubActiveClosure(ChallengeEventTypes.CHALLENGE_COMPLETED);
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(CLOSURE_ID))
                .thenReturn(List.of(new AttemptLiquidationConfirmationEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, NOW.minusSeconds(60))));
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of(appliedRevision(2)));

        AttemptLifeOutcomeResponse response = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertThat(response.status()).isEqualTo(AttemptLifeOutcomeStatus.PENDING);
        assertThat(response.resultRevision()).isEqualTo(2);
    }

    @Test
    @DisplayName("Rectified attempt with incremental life_delta but null net_life_delta remains PENDING")
    void rectifiedAttemptWithoutNetLifeDeltaRemainsPending() {
        stubActiveClosure(ChallengeEventTypes.CHALLENGE_COMPLETED);
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(CLOSURE_ID))
                .thenReturn(List.of(new AttemptLiquidationConfirmationEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, NOW.minusSeconds(60), -1, "LIFE_CONSUMED", 1)));
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of(appliedRevision(2)));
        when(propagations.findByAttemptIdOrderByResultRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of(AttemptResultPropagationEntity.builder()
                        .attemptId(ATTEMPT_ID)
                        .closureEventId(CLOSURE_ID)
                        .resultRevision(2)
                        .status(AttemptResultPropagationEntity.ADJUSTED)
                        .lifeDelta(1)
                        .netLifeDelta(null)
                        .resolvedAt(NOW.minusSeconds(5))
                        .build()));

        AttemptLifeOutcomeResponse response = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertThat(response.status()).isEqualTo(AttemptLifeOutcomeStatus.PENDING);
        assertThat(response.lifeDelta()).isNull();
        assertThat(response.resultRevision()).isEqualTo(2);
        assertThat(response.confirmedAt()).isNull();
    }

    @Test
    @DisplayName("Rectified attempt with confirmed net_life_delta for current revision returns confirmed outcome")
    void rectifiedAttemptWithNetLifeDeltaReturnsConfirmedOutcome() {
        Instant adjustedAt = NOW.minusSeconds(5);
        stubActiveClosure(ChallengeEventTypes.CHALLENGE_COMPLETED);
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(CLOSURE_ID))
                .thenReturn(List.of(new AttemptLiquidationConfirmationEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, NOW.minusSeconds(60), -1, "LIFE_CONSUMED", 1)));
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of(appliedRevision(2)));
        when(propagations.findByAttemptIdOrderByResultRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of(AttemptResultPropagationEntity.builder()
                        .attemptId(ATTEMPT_ID)
                        .closureEventId(CLOSURE_ID)
                        .resultRevision(2)
                        .status(AttemptResultPropagationEntity.ADJUSTED)
                        .lifeDelta(1)
                        .netLifeDelta(0)
                        .lifeReason("RECTIFIED_NO_LOSS")
                        .outcomeVersion(2)
                        .resolvedAt(adjustedAt)
                        .build()));

        AttemptLifeOutcomeResponse response = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertThat(response.status()).isEqualTo(AttemptLifeOutcomeStatus.CONFIRMED_NO_LOSS);
        assertThat(response.lifeDelta()).isZero();
        assertThat(response.reason()).isEqualTo("RECTIFIED_NO_LOSS");
        assertThat(response.resultRevision()).isEqualTo(2);
        assertThat(response.confirmedAt()).isEqualTo(adjustedAt);
    }

    @Test
    @DisplayName("An adjustment with a non-increasing outcome version remains pending")
    void rectifiedAttemptWithStaleOutcomeVersionRemainsPending() {
        stubActiveClosure(ChallengeEventTypes.CHALLENGE_COMPLETED);
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(CLOSURE_ID))
                .thenReturn(List.of(new AttemptLiquidationConfirmationEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, NOW.minusSeconds(60), -1, "LIFE_CONSUMED", 1)));
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of(appliedRevision(2)));
        when(propagations.findByAttemptIdOrderByResultRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of(AttemptResultPropagationEntity.builder()
                        .attemptId(ATTEMPT_ID).closureEventId(CLOSURE_ID).resultRevision(2)
                        .status(AttemptResultPropagationEntity.ADJUSTED).netLifeDelta(0)
                        .outcomeVersion(1).resolvedAt(NOW).build()));

        AttemptLifeOutcomeResponse response = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertThat(response.status()).isEqualTo(AttemptLifeOutcomeStatus.PENDING);
        assertThat(response.lifeDelta()).isNull();
    }

    @Test
    @DisplayName("Rectified attempt with unsettled earlier revision 2 while revision 3 is ADJUSTED remains PENDING")
    void rectifiedAttemptWithUnsettledEarlierRevisionRemainsPending() {
        stubActiveClosure(ChallengeEventTypes.CHALLENGE_COMPLETED);
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(CLOSURE_ID))
                .thenReturn(List.of(new AttemptLiquidationConfirmationEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, NOW.minusSeconds(60), 0, null, 1)));
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of(appliedRevision(2), appliedRevision(3)));
        when(propagations.findByAttemptIdOrderByResultRevisionAsc(ATTEMPT_ID))
                .thenReturn(List.of(
                        AttemptResultPropagationEntity.builder()
                                .attemptId(ATTEMPT_ID)
                                .closureEventId(CLOSURE_ID)
                                .resultRevision(2)
                                .status(AttemptResultPropagationEntity.REJECTED)
                                .build(),
                        AttemptResultPropagationEntity.builder()
                                .attemptId(ATTEMPT_ID)
                                .closureEventId(CLOSURE_ID)
                                .resultRevision(3)
                                .status(AttemptResultPropagationEntity.ADJUSTED)
                                .netLifeDelta(-1)
                                .resolvedAt(NOW.minusSeconds(5))
                                .build()));

        AttemptLifeOutcomeResponse response = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertThat(response.status()).isEqualTo(AttemptLifeOutcomeStatus.PENDING);
        assertThat(response.lifeDelta()).isNull();
        assertThat(response.resultRevision()).isEqualTo(3);
    }

    @Test
    @DisplayName("Pending reversal overrides confirmed initial closure and returns PENDING")
    void pendingReversalReturnsPending() {
        stubActiveClosure(ChallengeEventTypes.CHALLENGE_COMPLETED);
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(CLOSURE_ID))
                .thenReturn(List.of(new AttemptLiquidationConfirmationEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, NOW.minusSeconds(60), -1, "LIFE_CONSUMED", 1)));
        when(reversals.findByAttemptIdIn(List.of(ATTEMPT_ID)))
                .thenReturn(List.of(new AttemptReversalEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, "Professor reversal",
                        PROFESSOR_ID, "PROFESSOR", NOW.minusSeconds(10),
                        AttemptReversalStatus.PENDING, null, null, null, 1, null, null, null, null)));

        AttemptLifeOutcomeResponse response = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertThat(response.status()).isEqualTo(AttemptLifeOutcomeStatus.PENDING);
        assertThat(response.lifeDelta()).isNull();
        assertThat(response.reason()).isNull();
        assertThat(response.resultRevision()).isEqualTo(1);
        assertThat(response.confirmedAt()).isNull();
    }

    @Test
    @DisplayName("Applied reversal without net_life_delta remains PENDING without inventing zero")
    void appliedReversalWithoutNetLifeDeltaRemainsPending() {
        stubActiveClosure(ChallengeEventTypes.CHALLENGE_COMPLETED);
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(CLOSURE_ID))
                .thenReturn(List.of(new AttemptLiquidationConfirmationEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, NOW.minusSeconds(60), -1, "LIFE_CONSUMED", 1)));
        when(reversals.findByAttemptIdIn(List.of(ATTEMPT_ID)))
                .thenReturn(List.of(new AttemptReversalEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, "Professor reversal",
                        PROFESSOR_ID, "PROFESSOR", NOW.minusSeconds(10),
                        AttemptReversalStatus.APPLIED, null, UUID.randomUUID(), NOW.minusSeconds(5),
                        1, 1, null, null, null)));

        AttemptLifeOutcomeResponse response = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertThat(response.status()).isEqualTo(AttemptLifeOutcomeStatus.PENDING);
        assertThat(response.lifeDelta()).isNull();
        assertThat(response.resultRevision()).isEqualTo(1);
    }

    @Test
    @DisplayName("A legacy reversal with no locally recorded revision remains pending")
    void appliedLegacyReversalWithoutRecordedRevisionRemainsPending() {
        stubActiveClosure(ChallengeEventTypes.CHALLENGE_COMPLETED);
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(CLOSURE_ID))
                .thenReturn(List.of(new AttemptLiquidationConfirmationEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, NOW.minusSeconds(60), -1, "LIFE_CONSUMED", 1)));
        when(reversals.findByAttemptIdIn(List.of(ATTEMPT_ID)))
                .thenReturn(List.of(new AttemptReversalEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, "Professor reversal",
                        PROFESSOR_ID, "PROFESSOR", NOW.minusSeconds(10), AttemptReversalStatus.APPLIED,
                        null, UUID.randomUUID(), NOW.minusSeconds(5), null, 1, 0, "REVERSED", 2)));

        AttemptLifeOutcomeResponse response = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertThat(response.status()).isEqualTo(AttemptLifeOutcomeStatus.PENDING);
        assertThat(response.lifeDelta()).isNull();
    }

    @Test
    @DisplayName("Applied reversal with net_life_delta returns confirmed post-reversal outcome")
    void appliedReversalWithNetLifeDeltaReturnsConfirmedOutcome() {
        Instant reversedAt = NOW.minusSeconds(5);
        stubActiveClosure(ChallengeEventTypes.CHALLENGE_COMPLETED);
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(CLOSURE_ID))
                .thenReturn(List.of(new AttemptLiquidationConfirmationEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, NOW.minusSeconds(60), -1, "LIFE_CONSUMED", 1)));
        when(reversals.findByAttemptIdIn(List.of(ATTEMPT_ID)))
                .thenReturn(List.of(new AttemptReversalEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, "Professor reversal",
                        PROFESSOR_ID, "PROFESSOR", NOW.minusSeconds(10),
                        AttemptReversalStatus.APPLIED, null, UUID.randomUUID(), reversedAt,
                        1, 1, 0, "REVERSED", 2)));

        AttemptLifeOutcomeResponse response = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertThat(response.status()).isEqualTo(AttemptLifeOutcomeStatus.CONFIRMED_NO_LOSS);
        assertThat(response.lifeDelta()).isZero();
        assertThat(response.reason()).isEqualTo("REVERSED");
        assertThat(response.resultRevision()).isEqualTo(1);
        assertThat(response.confirmedAt()).isEqualTo(reversedAt);
    }

    @Test
    @DisplayName("Rejected reversal keeps the confirmed settlement and never exposes rejectionReason")
    void rejectedReversalKeepsConfirmedSettlementWithoutLeakingReason() {
        Instant confirmedAt = NOW.minusSeconds(60);
        stubActiveClosure(ChallengeEventTypes.CHALLENGE_COMPLETED);
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(CLOSURE_ID))
                .thenReturn(List.of(new AttemptLiquidationConfirmationEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, confirmedAt, -1, "LIFE_CONSUMED", 1)));
        when(reversals.findByAttemptIdIn(List.of(ATTEMPT_ID)))
                .thenReturn(List.of(new AttemptReversalEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, "Professor reversal",
                        PROFESSOR_ID, "PROFESSOR", NOW.minusSeconds(10),
                        AttemptReversalStatus.REJECTED, "REVERSAL_BLOCKED_BY_PENDING_HOLDS",
                        UUID.randomUUID(), NOW.minusSeconds(5), 1, null, null, null, null)));

        AttemptLifeOutcomeResponse response = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertThat(response.status()).isEqualTo(AttemptLifeOutcomeStatus.CONFIRMED_LOSS);
        assertThat(response.lifeDelta()).isEqualTo(-1);
        assertThat(response.reason()).isEqualTo("LIFE_CONSUMED");
        assertThat(response.confirmedAt()).isEqualTo(confirmedAt);
    }

    @Test
    @DisplayName("AFTER_CLOSE before due_date masks life outcome for students but exposes it to professors")
    void afterCloseBeforeDueDateMasksOutcomeForStudentsOnly() {
        version.setResultsVisibility(ResultsVisibility.AFTER_CLOSE);
        version.setDueDate(LocalDateTime.of(2026, 10, 12, 18, 0));
        stubActiveClosure(ChallengeEventTypes.CHALLENGE_COMPLETED);
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(CLOSURE_ID))
                .thenReturn(List.of(new AttemptLiquidationConfirmationEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, NOW.minusSeconds(30), -1, "LIFE_CONSUMED", 1)));
        when(courseAccess.belongsToProfessor(PROFESSOR_ID, COURSE_ID, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(true);

        AttemptLifeOutcomeResponse studentResponse = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
        AttemptLifeOutcomeResponse professorResponse = query.query(
                ATTEMPT_ID, PROFESSOR_ID, TestOrganizations.TEST_ORGANIZATION, false, true);

        assertThat(studentResponse.status()).isEqualTo(AttemptLifeOutcomeStatus.PENDING);
        assertThat(studentResponse.pendingReason()).isEqualTo(AttemptLifeOutcomePendingReason.RESULTS_HIDDEN);
        assertThat(studentResponse.lifeDelta()).isNull();
        assertThat(studentResponse.reason()).isNull();
        assertThat(studentResponse.resultRevision()).isNull();
        assertThat(studentResponse.confirmedAt()).isNull();

        assertThat(professorResponse.status()).isEqualTo(AttemptLifeOutcomeStatus.CONFIRMED_LOSS);
        assertThat(professorResponse.pendingReason()).isNull();
        assertThat(professorResponse.lifeDelta()).isEqualTo(-1);
        assertThat(professorResponse.resultRevision()).isEqualTo(1);
    }

    @Test
    @DisplayName("Open nodeExamMode masks life outcome for students until exam closes")
    void openExamModeMasksOutcomeForStudents() {
        attempt.setNodeExamMode(true);
        attempt.setExpiresAt(LocalDateTime.of(2026, 10, 10, 16, 0));
        AttemptLifeOutcomeResponse studentResponse = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);

        assertThat(studentResponse.status()).isEqualTo(AttemptLifeOutcomeStatus.PENDING);
        assertThat(studentResponse.pendingReason()).isEqualTo(AttemptLifeOutcomePendingReason.RESULTS_HIDDEN);
        assertThat(studentResponse.lifeDelta()).isNull();
        assertThat(studentResponse.resultRevision()).isNull();
        assertThat(studentResponse.confirmedAt()).isNull();
    }

    @Test
    @DisplayName("Pending grade revision, missing active closure, and reconciled snapshot outcomes")
    void pendingGradeRevisionMissingClosureAndReconciledSnapshots() {
        attempt.setChallengeVersionId(null);
        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of(
                AttemptGradeRevisionEntity.builder()
                        .id(UUID.randomUUID())
                        .attemptId(ATTEMPT_ID)
                        .sourceRevision(2)
                        .applicationStatus(AttemptGradeRectification.PENDING)
                        .build()));

        AttemptLifeOutcomeResponse pendingRevision = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
        assertThat(pendingRevision.status()).isEqualTo(AttemptLifeOutcomeStatus.PENDING);

        when(revisions.findByAttemptIdOrderBySourceRevisionAsc(ATTEMPT_ID)).thenReturn(List.of());
        when(outboxEvents.findByAggregateId(ATTEMPT_ID)).thenReturn(List.of());
        AttemptLifeOutcomeResponse missingClosure = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
        assertThat(missingClosure.status()).isEqualTo(AttemptLifeOutcomeStatus.PENDING);

        stubActiveClosure(ChallengeEventTypes.CHALLENGE_COMPLETED);
        when(confirmations.findByClosureEventIdOrderByReceivedAtDesc(CLOSURE_ID)).thenReturn(List.of(
                new AttemptLiquidationConfirmationEntity(
                        UUID.randomUUID(), CLOSURE_ID, ATTEMPT_ID, NOW.minusSeconds(60))));
        Instant reconciledAt = NOW.minusSeconds(10);
        when(reconciliations.findByAttemptIdOrderByOutcomeVersionDesc(ATTEMPT_ID)).thenReturn(List.of(
                AttemptLifeOutcomeReconciliationEntity.builder()
                        .id(UUID.randomUUID())
                        .attemptId(ATTEMPT_ID)
                        .closureEventId(CLOSURE_ID)
                        .resultRevision(1)
                        .outcomeVersion(1)
                        .netLifeDelta(-1)
                        .lifeReason("RECONCILED_LOSS")
                        .reversed(false)
                        .reconciledAt(reconciledAt)
                        .build()));

        AttemptLifeOutcomeResponse reconciled = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
        assertThat(reconciled.status()).isEqualTo(AttemptLifeOutcomeStatus.CONFIRMED_LOSS);
        assertThat(reconciled.reason()).isEqualTo("RECONCILED_LOSS");
        assertThat(reconciled.confirmedAt()).isEqualTo(reconciledAt);

        when(reconciliations.findByAttemptIdOrderByOutcomeVersionDesc(ATTEMPT_ID)).thenReturn(List.of(
                AttemptLifeOutcomeReconciliationEntity.builder()
                        .id(UUID.randomUUID())
                        .attemptId(ATTEMPT_ID)
                        .closureEventId(CLOSURE_ID)
                        .resultRevision(1)
                        .outcomeVersion(1)
                        .netLifeDelta(-1)
                        .reversed(true)
                        .reconciledAt(reconciledAt)
                        .build()));
        AttemptLifeOutcomeResponse mismatchReversal = query.query(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
        assertThat(mismatchReversal.status()).isEqualTo(AttemptLifeOutcomeStatus.UNVERIFIED);
    }

    private void stubActiveClosure(String eventType) {
        when(outboxEvents.findByAggregateId(ATTEMPT_ID)).thenReturn(List.of(
                OutboxEventEntity.builder()
                        .organizationId(TestOrganizations.TEST_ORGANIZATION)
                        .id(CLOSURE_ID)
                        .aggregateType(AttemptClosureOutbox.AGGREGATE_TYPE_ATTEMPT)
                        .aggregateId(ATTEMPT_ID)
                        .eventType(eventType)
                        .build()));
    }

    private static AttemptGradeRevisionEntity appliedRevision(int sourceRevision) {
        return AttemptGradeRevisionEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(ATTEMPT_ID)
                .sourceRevision(sourceRevision)
                .applicationStatus(AttemptGradeRectification.APPLIED)
                .build();
    }
}
