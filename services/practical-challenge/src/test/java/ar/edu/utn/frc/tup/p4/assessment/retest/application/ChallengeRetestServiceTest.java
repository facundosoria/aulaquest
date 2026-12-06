package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestRubricMode;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestGradingKind;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestLlmPolicy;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.AdjustCommand;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.GradeView;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.ClosedCourseGuard;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.CourseCohortUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentConflictException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentStaleException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingMembership;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingRole;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeConflictException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeValidationException;
import ar.edu.utn.frc.tup.p4.assessment.retest.application.ChallengeRetestService.BatchView;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestBatch;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestCandidate;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItem;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemStatus;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.AiReinference;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemView;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestReasonCode;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository.CandidateRow;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.FieldIssue;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The retest of the submitted attempts of a challenge: who can ask, which attempts qualify, the idempotent
 * request, the summary a professor decides on and the one confirmation that appends the grade revisions.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ChallengeRetestServiceTest {

    private static final String CHALLENGE = "challenge-1";
    private static final String PROFESSOR = "professor-1";
    private static final String COLLEAGUE = "professor-2";
    private static final String COHORT = "cohort-1";
    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final String NEW_TESTS = "b".repeat(40);
    private static final String OLD_TESTS = "a".repeat(40);
    private static final Instant NOW = Instant.parse("2026-10-30T12:00:00Z");
    private static final String REASON = "Fixed the expected output of case 3";

    @Mock
    private PracticalChallengeJpaRepository challenges;
    @Mock
    private RetestRepository retests;
    @Mock
    private AttemptGradeAdjustmentService adjustments;
    @Mock
    private ClosedCourseGuard closedCourse;
    @Mock
    private OrganizationAccess organizationAccess;
    @Mock
    private PlanRetestGrader planGrader;
    @Mock
    private RetestBaselines baselines;
    @Mock
    private PlatformTransactionManager transactionManager;
    @Mock
    private PracticalChallengeEntity challenge;
    @Mock
    private TeachingMembershipPort teachingMemberships;

    private ChallengeRetestService service;
    private RetestChallenges retestChallenges;

    @BeforeEach
    void wire() {
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        lenient().when(retests.move(any(), any(), any(), any(), any())).thenReturn(true);
        lenient().when(planGrader.assess(any(), any())).thenAnswer(call -> call.getArgument(1));
        when(challenge.getId()).thenReturn(CHALLENGE);
        when(challenge.getUserCreatorId()).thenReturn(PROFESSOR);
        when(challenge.getOrganizationId()).thenReturn(ORGANIZATION);
        when(challenge.getTestsVersionCommitSha()).thenReturn(NEW_TESTS);
        when(challenges.findByIdWithCatalog(CHALLENGE)).thenReturn(Optional.of(challenge));
        lenient().when(organizationAccess.missingResource(any())).thenAnswer(call -> call.getArgument(0));
        lenient().when(teachingMemberships.teachingMembershipOf(any(), any())).thenReturn(Optional.empty());
        ChallengeAccessPolicy accessPolicy = new ChallengeAccessPolicy(new RequestTeachingMemberships(teachingMemberships));
        accessPolicy.setOrganizationAccess(organizationAccess);
        retestChallenges = new RetestChallenges(challenges, retests, accessPolicy, baselines);
        service = new ChallengeRetestService(retestChallenges, retests,
                adjustments, closedCourse, planGrader, new TransactionTemplate(transactionManager),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void aCallerWhoDoesNotOwnTheChallengeOrAMissingChallengeAreTheSame404() {
        assertThatThrownBy(() -> service.candidates(CHALLENGE, "someone-else"))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        when(challenges.findByIdWithCatalog("missing")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.candidates("missing", PROFESSOR))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        verify(retests, never()).findCandidateRows(any(), any(), any());
    }

    @Test
    void aProfessorOfTheCohortWhoDidNotCreateTheChallengeCanListAndAskForABatch() {
        inCohort(COLLEAGUE, TeachingRole.PROFESSOR);
        gradedAndCurrentAndAdjusted();

        assertThat(service.candidates(CHALLENGE, COLLEAGUE)).hasSize(3);
        RetestBatch batch = service.request(CHALLENGE, COLLEAGUE,
                new RetestRequestCommand(null, REASON, "key-colleague", null, null));

        assertThat(batch.requestedBy()).isEqualTo(COLLEAGUE);
        assertThat(storedItems()).extracting(RetestItem::attemptId).containsExactly("graded");
    }

    @Test
    void theCreatorHasNoPrivilegeOfItsOwnInsideTheCohort() {
        inCohort(COLLEAGUE, TeachingRole.PROFESSOR);

        assertThatThrownBy(() -> service.candidates(CHALLENGE, PROFESSOR))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        verify(retests, never()).findCandidateRows(any(), any(), any());
    }

    @Test
    void aReadOnlyTeacherSeesTheRetestsButCannotAskAuthorizeRetryOrConfirm() {
        inCohort(COLLEAGUE, TeachingRole.PROFESSOR_READ_ONLY);
        UUID batchId = UUID.randomUUID();
        when(retests.findBatches(CHALLENGE)).thenReturn(List.of(batch(null)));

        assertThat(service.batches(CHALLENGE, COLLEAGUE)).hasSize(1);
        assertThatThrownBy(() -> service.request(CHALLENGE, COLLEAGUE,
                new RetestRequestCommand(null, REASON, "key-read-only", null, null)))
                .isInstanceOf(PracticalChallengeEditForbiddenException.class);
        assertThatThrownBy(() -> service.authorizeAi(CHALLENGE, batchId, COLLEAGUE))
                .isInstanceOf(PracticalChallengeEditForbiddenException.class);
        assertThatThrownBy(() -> service.retry(CHALLENGE, batchId, "graded", COLLEAGUE))
                .isInstanceOf(PracticalChallengeEditForbiddenException.class);
        assertThatThrownBy(() -> service.confirm(CHALLENGE, batchId, COLLEAGUE, Set.of()))
                .isInstanceOf(PracticalChallengeEditForbiddenException.class);
        verify(retests, never()).findBatch(any(), any());
    }

    @Test
    void aPublishedChallengeComparesWithItsNewestRevisionNotWithAnEditInProgress() {
        publishedWithTests(OLD_TESTS);
        when(retests.findCandidateRows(CHALLENGE, ORGANIZATION, OLD_TESTS)).thenReturn(List.of(
                row("graded", OLD_TESTS, "70.00", null, "GIT", "INTERNAL", false, false)));

        List<RetestCandidate> candidates = service.candidates(CHALLENGE, PROFESSOR);

        assertThat(candidates).extracting(RetestCandidate::outdated).containsExactly(false);
        verify(retests, never()).findCandidateRows(CHALLENGE, ORGANIZATION, NEW_TESTS);
    }

    @Test
    void aBatchOfAPublishedChallengePinsTheTestsOfItsNewestRevision() {
        publishedWithTests("9".repeat(40));
        when(retests.findCandidateRows(CHALLENGE, ORGANIZATION, "9".repeat(40))).thenReturn(List.of(
                row("graded", OLD_TESTS, "70.00", null, "GIT", "INTERNAL", false, false)));

        RetestBatch batch = service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(null, REASON, "key-rev",
                null, null));

        assertThat(batch.testsSha()).isEqualTo("9".repeat(40));
    }

    private void publishedWithTests(String testsSha) {
        ar.edu.utn.frc.tup.p4.publication.domain.PublicationSnapshot snapshot =
                new ar.edu.utn.frc.tup.p4.publication.domain.PublicationSnapshot(CHALLENGE, "draft-1", "a".repeat(40),
                        testsSha, UUID.randomUUID(), "1".repeat(64), "2".repeat(64), "3".repeat(64), List.of(),
                        "4".repeat(64));
        ar.edu.utn.frc.tup.p4.publication.application.PublicationStore store =
                mock(ar.edu.utn.frc.tup.p4.publication.application.PublicationStore.class);
        when(store.findLatest(CHALLENGE)).thenReturn(Optional.of(
                new ar.edu.utn.frc.tup.p4.publication.application.PublicationStore.StoredPublication("op-1", "fp",
                        snapshot, NOW, 2)));
        retestChallenges.setPublications(store);
    }

    @Test
    void theOrganizationOfTheChallengeIsCheckedBeforeAnythingIsRead() {
        service.candidates(CHALLENGE, PROFESSOR);
        verify(organizationAccess).requireChallenge(challenge);
    }

    @Test
    void candidatesSayWhichAttemptsWereGradedWithOlderTestsAndWhyTheOthersCannotRunAgain() {
        when(retests.findCandidateRows(CHALLENGE, ORGANIZATION, NEW_TESTS)).thenReturn(List.of(
                row("graded", OLD_TESTS, "70.00", null, "GIT", "INTERNAL", false, false),
                row("unrecorded", null, "60.00", null, "GIT", "INTERNAL", false, false),
                row("current", NEW_TESTS, "50.00", null, "GIT", "INTERNAL", false, false),
                row("adjusted", OLD_TESTS, "50.00", 3, "GIT", "INTERNAL", false, false),
                row("ungraded", OLD_TESTS, null, null, "GIT", "INTERNAL", false, false),
                row("planned", OLD_TESTS, "40.00", null, "GIT", "INTERNAL", false, true),
                row("owned", OLD_TESTS, "40.00", null, "GIT", "INTERNAL", true, false),
                row("ai", OLD_TESTS, "40.00", null, "GIT", "LLM", false, false),
                row("inline", OLD_TESTS, "40.00", null, "INLINE", "INTERNAL", false, false)));

        List<RetestCandidate> candidates = service.candidates(CHALLENGE, PROFESSOR);

        assertThat(candidates).extracting(RetestCandidate::attemptId, RetestCandidate::outdated,
                RetestCandidate::eligible, RetestCandidate::skipReason).containsExactly(
                org.assertj.core.groups.Tuple.tuple("graded", true, true, null),
                org.assertj.core.groups.Tuple.tuple("unrecorded", true, true, null),
                org.assertj.core.groups.Tuple.tuple("current", false, true, null),
                org.assertj.core.groups.Tuple.tuple("adjusted", true, false, RetestReasonCode.ADJUSTED_BY_PROFESSOR),
                org.assertj.core.groups.Tuple.tuple("ungraded", true, false, RetestReasonCode.NOT_GRADED),
                org.assertj.core.groups.Tuple.tuple("planned", true, true, null),
                org.assertj.core.groups.Tuple.tuple("owned", true, false, RetestReasonCode.UNSUPPORTED_GRADING),
                org.assertj.core.groups.Tuple.tuple("ai", true, false, RetestReasonCode.UNSUPPORTED_GRADING),
                org.assertj.core.groups.Tuple.tuple("inline", true, false,
                        RetestReasonCode.NOT_A_REPOSITORY_ATTEMPT));
        assertThat(candidates.get(5).gradingKind()).isEqualTo(RetestGradingKind.PLAN);
        assertThat(candidates.get(0).gradingKind()).isEqualTo(RetestGradingKind.ENGINE);
        RetestCandidate adjusted = candidates.get(3);
        assertThat(adjusted.currentRevision()).isEqualTo(3);
        assertThat(adjusted.currentQuality()).isEqualByComparingTo("80.00");
        assertThat(candidates.get(0).currentRevision()).isEqualTo(1);
    }

    @Test
    void aRefactoringAttemptNeedsTheBaselineOfTheNewTestsToo() {
        ChallengeTypeEntity type = mock(ChallengeTypeEntity.class);
        when(type.getId()).thenReturn("java-refactoring-v1");
        when(challenge.getChallengeType()).thenReturn(type);
        when(retests.findCandidateRows(CHALLENGE, ORGANIZATION, NEW_TESTS)).thenReturn(List.of(
                refactoring("ready", true), refactoring("missing", false)));

        assertThat(service.candidates(CHALLENGE, PROFESSOR)).extracting(RetestCandidate::attemptId,
                RetestCandidate::eligible, RetestCandidate::skipReason).containsExactly(
                org.assertj.core.groups.Tuple.tuple("ready", true, null),
                org.assertj.core.groups.Tuple.tuple("missing", false, RetestReasonCode.BASELINE_NOT_READY));

        service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(List.of("ready"), REASON, "key-rf", null, null));

        verify(baselines).requestIfNeeded(challenge);
    }

    @Test
    void anAttemptWhoseNewestRevisionCameFromARetestCanBeRetestedAgain() {
        when(retests.findCandidateRows(CHALLENGE, ORGANIZATION, NEW_TESTS)).thenReturn(List.of(
                new CandidateRow("again", "s", "c", "c".repeat(40), "INTERNAL", false, "GIT", OLD_TESTS,
                        new BigDecimal("50.00"), 2, new BigDecimal("80.00"), false, null, false, false, false, true,
                        null, null),
                new CandidateRow("manual", "s", "c", "c".repeat(40), "INTERNAL", false, "GIT", OLD_TESTS,
                        new BigDecimal("50.00"), 2, new BigDecimal("80.00"), false, null, false, false, false,
                        false, null, null)));

        List<RetestCandidate> candidates = service.candidates(CHALLENGE, PROFESSOR);

        assertThat(candidates).extracting(RetestCandidate::attemptId, RetestCandidate::eligible,
                RetestCandidate::skipReason, RetestCandidate::currentRevision).containsExactly(
                org.assertj.core.groups.Tuple.tuple("again", true, null, 2),
                org.assertj.core.groups.Tuple.tuple("manual", false, RetestReasonCode.ADJUSTED_BY_PROFESSOR, 2));
        assertThat(candidates.get(0).currentQuality()).isEqualByComparingTo("80.00");
    }

    private static CandidateRow refactoring(String id, boolean baselineReady) {
        return new CandidateRow(id, "student", "cohort", "c".repeat(40), "INTERNAL", false, "GIT", OLD_TESTS, new BigDecimal("70.00"), null, null, false, null, false, baselineReady, false, false, null, null);
    }

    @Test
    void asBatchForAllQueuesOnlyTheEligibleAttemptsGradedWithOlderTests() {
        gradedAndCurrentAndAdjusted();

        RetestBatch batch = service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(null, " " + REASON + " ", "key-1", null, null));

        assertThat(batch.testsSha()).isEqualTo(NEW_TESTS);
        assertThat(batch.organizationId()).isEqualTo(ORGANIZATION);
        assertThat(batch.reason()).isEqualTo(REASON);
        assertThat(batch.requestedBy()).isEqualTo(PROFESSOR);
        List<RetestItem> items = storedItems();
        assertThat(items).extracting(RetestItem::attemptId).containsExactly("graded");
        assertThat(items.get(0).status()).isEqualTo(RetestItemStatus.QUEUED);
        assertThat(items.get(0).previousQuality()).isEqualByComparingTo("70.00");
        assertThat(items.get(0).previousRevision()).isEqualTo(1);
        verify(retests).insertBatch(batch);
    }

    @Test
    void namedAttemptsAreQueuedEvenIfTheirTestsAreCurrentAndTheIneligibleOnesAreStoredAsSkipped() {
        gradedAndCurrentAndAdjusted();

        service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(List.of("current", "adjusted"), REASON, "key-2", null, null));

        List<RetestItem> items = storedItems();
        assertThat(items).extracting(RetestItem::attemptId, RetestItem::status, RetestItem::reasonCode).containsExactly(
                org.assertj.core.groups.Tuple.tuple("current", RetestItemStatus.QUEUED, null),
                org.assertj.core.groups.Tuple.tuple("adjusted", RetestItemStatus.SKIPPED,
                        RetestReasonCode.ADJUSTED_BY_PROFESSOR));
    }

    @Test
    void anAttemptThatIsNotASubmittedAttemptOfTheChallengeIsNotFound() {
        gradedAndCurrentAndAdjusted();

        assertThatThrownBy(() -> service.request(CHALLENGE, PROFESSOR,
                new RetestRequestCommand(List.of("graded", "of-another-challenge"), REASON, "key-3", null, null)))
                .isInstanceOf(EvidenceAttemptNotFoundException.class);
        verify(retests, never()).insertBatch(any());
    }

    @Test
    void aRequestWithNothingToRunIsAConflictAndStoresNothing() {
        when(retests.findCandidateRows(CHALLENGE, ORGANIZATION, NEW_TESTS)).thenReturn(List.of(
                row("current", NEW_TESTS, "50.00", null, "GIT", "INTERNAL", false, false)));

        assertThatThrownBy(() -> service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(null, REASON, "key-4", null, null)))
                .isInstanceOf(RegradeConflictException.class);
        verify(retests, never()).insertBatch(any());
    }

    @Test
    void aChallengeWithoutATestsVersionCannotBeRetested() {
        when(challenge.getTestsVersionCommitSha()).thenReturn(" ");

        assertThatThrownBy(() -> service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(null, REASON, "key-5", null, null)))
                .isInstanceOf(RegradeConflictException.class);
    }

    @Test
    void everyRejectedFieldIsListedWithItsCode() {
        assertInvalid(new RetestRequestCommand(null, "  ", null, null, null), "idempotency_key");
        assertInvalid(new RetestRequestCommand(List.of(), REASON, "k", null, null), "attempt_ids");
        assertInvalid(new RetestRequestCommand(List.of("a", "a"), REASON, "k", null, null), "attempt_ids");
        assertInvalid(new RetestRequestCommand(java.util.Arrays.asList("a", " "), REASON, "k", null, null), "attempt_ids");
        assertInvalid(new RetestRequestCommand(null, "x".repeat(2001), "k".repeat(65), null, null), "reason", "idempotency_key");
        verify(retests, never()).insertBatch(any());
    }

    @Test
    void theSameKeyAndBodyAnswersWithTheBatchAlreadyCreated() {
        gradedAndCurrentAndAdjusted();
        RetestBatch first = service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(null, REASON, "key-6", null, null));
        when(retests.findBatchByKey(CHALLENGE, "key-6")).thenReturn(Optional.of(first));

        RetestBatch again = service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(null, REASON, "key-6", null, null));

        assertThat(again).isEqualTo(first);
        verify(retests).insertBatch(any());
    }

    @Test
    void theSameKeyWithAnotherBodyIsAConflict() {
        gradedAndCurrentAndAdjusted();
        RetestBatch first = service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(null, REASON, "key-7", null, null));
        when(retests.findBatchByKey(CHALLENGE, "key-7")).thenReturn(Optional.of(first));

        assertThatThrownBy(() -> service.request(CHALLENGE, PROFESSOR,
                new RetestRequestCommand(List.of("graded"), REASON, "key-7", null, null))).isInstanceOf(RegradeConflictException.class);
        assertThatThrownBy(() -> service.request(CHALLENGE, PROFESSOR,
                new RetestRequestCommand(null, "Another reason", "key-7", null, null))).isInstanceOf(RegradeConflictException.class);
    }

    @Test
    void theOrderOfTheNamedAttemptsDoesNotChangeTheHashOfTheRequest() {
        gradedAndCurrentAndAdjusted();
        RetestBatch first = service.request(CHALLENGE, PROFESSOR,
                new RetestRequestCommand(List.of("graded", "current"), REASON, "key-8", null, null));
        when(retests.findBatchByKey(CHALLENGE, "key-8")).thenReturn(Optional.of(first));

        assertThat(service.request(CHALLENGE, PROFESSOR,
                new RetestRequestCommand(List.of("current", "graded"), REASON, "key-8", null, null))).isEqualTo(first);
    }

    @Test
    void theViewSummarizesHowManyGradesRiseFallStayAndFail() {
        RetestBatch batch = batch(null);
        when(retests.findBatch(CHALLENGE, batch.batchId())).thenReturn(Optional.of(batch));
        when(retests.findItems(batch.batchId())).thenReturn(List.of(
                dispatched("up", "50.00", RegradeStatus.COMPLETED, "80.00"),
                dispatched("down", "50.00", RegradeStatus.COMPLETED, "20.00"),
                dispatched("same", "50.00", RegradeStatus.COMPLETED, "50.00"),
                dispatched("broken", "50.00", RegradeStatus.NO_COMPILE, null),
                dispatched("error", "50.00", RegradeStatus.ERROR, null),
                dispatched("running", "50.00", RegradeStatus.PENDING, null),
                view("waiting", RetestItemStatus.QUEUED, "50.00", null),
                view("skipped", RetestItemStatus.SKIPPED, null, null),
                view("failed", RetestItemStatus.FAILED, "50.00", null)));

        BatchView view = service.view(CHALLENGE, batch.batchId(), PROFESSOR);

        RetestSummary summary = view.summary();
        assertThat(summary.total()).isEqualTo(9);
        assertThat(summary.ready()).isEqualTo(4);
        assertThat(summary.rising()).isEqualTo(1);
        assertThat(summary.falling()).isEqualTo(2);
        assertThat(summary.unchanged()).isEqualTo(1);
        assertThat(summary.noLongerCompiling()).isEqualTo(1);
        assertThat(summary.running()).isEqualTo(1);
        assertThat(summary.waiting()).isEqualTo(1);
        assertThat(summary.failed()).isEqualTo(2);
        assertThat(summary.skipped()).isEqualTo(1);
        assertThat(summary.finished()).isFalse();
    }

    @Test
    void aConfirmedBatchCountsItsOutcomesAndKeepsTheMovementOfTheAppliedGrades() {
        RetestBatch batch = batch(NOW);
        mockBatch(batch,
                settled("applied", RetestItemStatus.APPLIED, "50.00", "80.00"),
                settled("unchanged", RetestItemStatus.UNCHANGED, "50.00", "50.00"),
                settled("excluded", RetestItemStatus.EXCLUDED, "50.00", "10.00"),
                settled("superseded", RetestItemStatus.SUPERSEDED, "50.00", "90.00"),
                settled("conflict", RetestItemStatus.CONFLICT, "50.00", "20.00"));

        RetestSummary summary = service.view(CHALLENGE, batch.batchId(), PROFESSOR).summary();

        assertThat(summary.applied()).isEqualTo(1);
        assertThat(summary.unchangedConfirmed()).isEqualTo(1);
        assertThat(summary.excluded()).isEqualTo(1);
        assertThat(summary.superseded()).isEqualTo(1);
        assertThat(summary.conflict()).isEqualTo(1);
        assertThat(summary.ready()).isZero();
        assertThat(summary.rising()).as("only the applied grade moved up").isEqualTo(1);
        assertThat(summary.falling()).isZero();
        assertThat(summary.unchanged()).as("the confirmed grade that stayed is still read as unchanged").isEqualTo(1);
        assertThat(summary.finished()).isTrue();
    }

    @Test
    void aBatchOfAnotherChallengeIsNotFound() {
        UUID batchId = UUID.randomUUID();
        when(retests.findBatch(CHALLENGE, batchId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.view(CHALLENGE, batchId, PROFESSOR))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void theBatchesOfAChallengeWithoutACohortAreListedForItsCreatorOnly() {
        RetestBatch batch = batch(null);
        when(retests.findBatches(CHALLENGE)).thenReturn(List.of(batch));

        assertThat(service.batches(CHALLENGE, PROFESSOR)).containsExactly(batch);
        assertThatThrownBy(() -> service.batches(CHALLENGE, "someone-else"))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void confirmingAppendsOneRevisionPerChangedGradeAndLeavesTheRestAlone() {
        RetestBatch batch = batch(null);
        mockBatch(batch,
                dispatched("up", "50.00", RegradeStatus.COMPLETED, "80.00"),
                dispatched("down", "50.00", RegradeStatus.NO_COMPILE, null),
                dispatched("same", "50.00", RegradeStatus.COMPLETED, "50.00"),
                dispatched("moved", "50.00", RegradeStatus.COMPLETED, "90.00"),
                dispatched("excluded", "50.00", RegradeStatus.COMPLETED, "10.00"),
                dispatched("error", "50.00", RegradeStatus.ERROR, null));
        grade("up", "50.00", 1);
        grade("down", "50.00", 1);
        grade("same", "50.00", 1);
        grade("moved", "65.00", 2);
        UUID adjustmentUp = UUID.randomUUID();
        UUID adjustmentDown = UUID.randomUUID();
        when(adjustments.adjustIfCurrent(eq("up"), eq(PROFESSOR), any(), anyInt(), eq(GradeAdjustmentOrigin.RETEST))).thenReturn(adjustment("up", adjustmentUp));
        when(adjustments.adjustIfCurrent(eq("down"), eq(PROFESSOR), any(), anyInt(), eq(GradeAdjustmentOrigin.RETEST))).thenReturn(adjustment("down", adjustmentDown));

        service.confirm(CHALLENGE, batch.batchId(), PROFESSOR, Set.of("excluded"));

        ArgumentCaptor<AdjustCommand> command = ArgumentCaptor.forClass(AdjustCommand.class);
        verify(adjustments).adjustIfCurrent(eq("up"), eq(PROFESSOR), command.capture(), anyInt(), eq(GradeAdjustmentOrigin.RETEST));
        assertThat(command.getValue().quality()).isEqualByComparingTo("80.00");
        assertThat(command.getValue().reason()).startsWith("Retest after a change of the challenge tests (batch "
                + batch.batchId() + "): ").endsWith(REASON);
        assertThat(command.getValue().codeReviewId()).isNull();
        verify(adjustments).adjustIfCurrent(eq("down"), eq(PROFESSOR), any(), anyInt(), eq(GradeAdjustmentOrigin.RETEST));
        verify(adjustments, never()).adjustIfCurrent(eq("same"), any(), any(), anyInt(), eq(GradeAdjustmentOrigin.RETEST));
        verify(adjustments, never()).adjustIfCurrent(eq("moved"), any(), any(), anyInt(), eq(GradeAdjustmentOrigin.RETEST));
        verify(retests).move(itemId("up"), RetestItemStatus.DISPATCHED, RetestItemStatus.APPLIED, null, adjustmentUp);
        verify(retests).move(itemId("down"), RetestItemStatus.DISPATCHED, RetestItemStatus.APPLIED, null,
                adjustmentDown);
        verify(retests).move(itemId("same"), RetestItemStatus.DISPATCHED, RetestItemStatus.UNCHANGED, null, null);
        verify(retests).moveWithDetail(eq(itemId("moved")), eq(RetestItemStatus.DISPATCHED),
                eq(RetestItemStatus.SUPERSEDED), eq(RetestReasonCode.GRADE_CHANGED), isNull(), anyString());
        verify(retests).move(itemId("excluded"), RetestItemStatus.DISPATCHED, RetestItemStatus.EXCLUDED, null, null);
        verify(retests).moveWithDetail(eq(itemId("error")), eq(RetestItemStatus.DISPATCHED),
                eq(RetestItemStatus.FAILED), eq(RetestReasonCode.RUN_FAILED), isNull(), anyString());
        verify(retests).confirm(batch.batchId(), PROFESSOR, NOW);
    }

    @Test
    void aNewGradeNeverReachesAClosedCourseNorABrokenCohortLookup() {
        RetestBatch batch = batch(null);
        mockBatch(batch, dispatched("closed", "50.00", RegradeStatus.COMPLETED, "80.00"));
        when(retests.findCohort("closed")).thenReturn(Optional.of("cohort-1"));
        org.mockito.Mockito.doThrow(new GradeAdjustmentConflictException("closed")).when(closedCourse)
                .assertOpen("cohort-1");

        service.confirm(CHALLENGE, batch.batchId(), PROFESSOR, null);

        verify(retests).moveWithDetail(eq(itemId("closed")), eq(RetestItemStatus.DISPATCHED),
                eq(RetestItemStatus.CONFLICT), eq(RetestReasonCode.COURSE_CLOSED), isNull(), anyString());
        verify(adjustments, never()).adjustIfCurrent(any(), any(), any(), anyInt(), eq(GradeAdjustmentOrigin.RETEST));

        org.mockito.Mockito.doThrow(new CourseCohortUnavailableException(new RuntimeException("down"))).when(closedCourse)
                .assertOpen("cohort-1");
        assertThatThrownBy(() -> service.confirm(CHALLENGE, batch.batchId(), PROFESSOR, null))
                .isInstanceOf(CourseCohortUnavailableException.class);
        verify(retests, org.mockito.Mockito.times(1)).confirm(any(), any(), any());
    }

    @Test
    void anAttemptThatFailedARequiredMinimumIsNeverRevisedByARetest() {
        RetestBatch batch = batch(null);
        mockBatch(batch, dispatched("minimums", "50.00", RegradeStatus.COMPLETED, "80.00"));
        when(adjustments.view("minimums")).thenReturn(new GradeView("minimums", 1, new BigDecimal("50.00"),
                Boolean.FALSE, List.of()));

        service.confirm(CHALLENGE, batch.batchId(), PROFESSOR, Set.of());

        verify(retests).moveWithDetail(eq(itemId("minimums")), eq(RetestItemStatus.DISPATCHED),
                eq(RetestItemStatus.CONFLICT), eq(RetestReasonCode.MINIMUMS_NOT_MET), isNull(), anyString());
        verify(adjustments, org.mockito.Mockito.never()).adjustIfCurrent(eq("minimums"), any(), any(), anyInt(), eq(GradeAdjustmentOrigin.RETEST));
    }

    @Test
    void anAdjustmentThatIsRefusedLeavesTheItemAsAConflictAndTheBatchGoesOn() {
        RetestBatch batch = batch(null);
        mockBatch(batch, dispatched("refused", "50.00", RegradeStatus.COMPLETED, "80.00"));
        grade("refused", "50.00", 1);
        when(adjustments.adjustIfCurrent(eq("refused"), any(), any(), anyInt(), eq(GradeAdjustmentOrigin.RETEST))).thenThrow(new GradeAdjustmentConflictException("no"));

        service.confirm(CHALLENGE, batch.batchId(), PROFESSOR, Set.of());

        verify(retests).moveWithDetail(eq(itemId("refused")), eq(RetestItemStatus.DISPATCHED),
                eq(RetestItemStatus.CONFLICT), eq(RetestReasonCode.ADJUSTMENT_REFUSED), isNull(), anyString());
        verify(retests).confirm(batch.batchId(), PROFESSOR, NOW);
    }

    @Test
    void aGradeThatChangedUnderTheAttemptLockSupersedesTheItemInsteadOfBeingOverwritten() {
        RetestBatch batch = batch(null);
        mockBatch(batch, dispatched("raced", "50.00", RegradeStatus.COMPLETED, "80.00"));
        grade("raced", "50.00", 1);
        when(adjustments.adjustIfCurrent(eq("raced"), any(), any(), anyInt(), eq(GradeAdjustmentOrigin.RETEST)))
                .thenThrow(new GradeAdjustmentStaleException());

        service.confirm(CHALLENGE, batch.batchId(), PROFESSOR, Set.of());

        verify(retests).moveWithDetail(eq(itemId("raced")), eq(RetestItemStatus.DISPATCHED),
                eq(RetestItemStatus.SUPERSEDED), eq(RetestReasonCode.GRADE_CHANGED), isNull(), anyString());
        verify(retests, never()).move(any(), any(), eq(RetestItemStatus.APPLIED), any(), any());
    }

    @Test
    void anItemThatLeftDispatchedWhileItsRevisionWasAppendedMakesTheConfirmationFail() {
        RetestBatch batch = batch(null);
        mockBatch(batch, dispatched("twice", "50.00", RegradeStatus.COMPLETED, "80.00"));
        grade("twice", "50.00", 1);
        when(adjustments.adjustIfCurrent(eq("twice"), any(), any(), anyInt(), eq(GradeAdjustmentOrigin.RETEST)))
                .thenReturn(adjustment("twice", UUID.randomUUID()));
        when(retests.move(eq(itemId("twice")), any(), eq(RetestItemStatus.APPLIED), any(), any())).thenReturn(false);

        assertThatThrownBy(() -> service.confirm(CHALLENGE, batch.batchId(), PROFESSOR, Set.of()))
                .isInstanceOf(IllegalStateException.class);
        verify(retests, never()).confirm(any(), any(), any());
    }

    @Test
    void aRequestThatLosesTheRaceOnTheIdempotencyKeyAnswersWithTheBatchThatWon() {
        gradedAndCurrentAndAdjusted();
        RetestBatch winner = service.request(CHALLENGE, PROFESSOR,
                new RetestRequestCommand(null, REASON, "key-race", null, null));
        org.mockito.Mockito.clearInvocations(retests);
        doThrow(new org.springframework.dao.DuplicateKeyException("uq")).when(retests).insertBatch(any());
        when(retests.findBatchByKey(CHALLENGE, "key-race")).thenReturn(Optional.empty(), Optional.of(winner));

        RetestBatch answer = service.request(CHALLENGE, PROFESSOR,
                new RetestRequestCommand(null, REASON, "key-race", null, null));

        assertThat(answer).isEqualTo(winner);
    }

    @Test
    void aFailureStoringTheItemsRollsBackTheTransactionOfTheBatch() {
        gradedAndCurrentAndAdjusted();
        doThrow(new IllegalStateException("db down")).when(retests).insertItems(anyList());

        assertThatThrownBy(() -> service.request(CHALLENGE, PROFESSOR,
                new RetestRequestCommand(null, REASON, "key-half", null, null)))
                .isInstanceOf(IllegalStateException.class);
        verify(transactionManager).rollback(any());
    }

    @Test
    void aBatchThatIsStillRunningCannotBeConfirmed() {
        RetestBatch batch = batch(null);
        mockBatch(batch, dispatched("running", "50.00", RegradeStatus.PENDING, null),
                view("waiting", RetestItemStatus.QUEUED, "50.00", null));

        assertThatThrownBy(() -> service.confirm(CHALLENGE, batch.batchId(), PROFESSOR, null))
                .isInstanceOf(RegradeConflictException.class);
        verify(retests, never()).confirm(any(), any(), any());
    }

    @Test
    void confirmingTwiceChangesNothingTheSecondTime() {
        RetestBatch confirmed = batch(NOW);
        mockBatch(confirmed, dispatched("up", "50.00", RegradeStatus.COMPLETED, "80.00"));

        BatchView view = service.confirm(CHALLENGE, confirmed.batchId(), PROFESSOR, null);

        assertThat(view.batch().isConfirmed()).isTrue();
        verify(adjustments, never()).adjustIfCurrent(any(), any(), any(), anyInt(), eq(GradeAdjustmentOrigin.RETEST));
        verify(retests, never()).confirm(any(), any(), any());
    }

    @Test
    void anExcludedAttemptThatIsNotInTheBatchIsNotFound() {
        RetestBatch batch = batch(null);
        mockBatch(batch, dispatched("up", "50.00", RegradeStatus.COMPLETED, "80.00"));

        assertThatThrownBy(() -> service.confirm(CHALLENGE, batch.batchId(), PROFESSOR, Set.of("stranger")))
                .isInstanceOf(EvidenceAttemptNotFoundException.class);
        verify(adjustments, never()).adjustIfCurrent(any(), any(), any(), anyInt(), eq(GradeAdjustmentOrigin.RETEST));
    }

    @Test
    void theReasonOfAGradeRevisionNeverExceedsTheLimitOfTheAdjustments() {
        RetestBatch batch = new RetestBatch(UUID.randomUUID(), ORGANIZATION, CHALLENGE, NEW_TESTS, "r".repeat(2000), PROFESSOR, NOW, "key", "h", RetestLlmPolicy.KEEP, RetestRubricMode.PINNED, null, null);
        mockBatch(batch, dispatched("long", "50.00", RegradeStatus.COMPLETED, "80.00"));
        grade("long", "50.00", 1);
        when(adjustments.adjustIfCurrent(eq("long"), any(), any(), anyInt(), eq(GradeAdjustmentOrigin.RETEST))).thenReturn(adjustment("long", UUID.randomUUID()));

        service.confirm(CHALLENGE, batch.batchId(), PROFESSOR, null);

        ArgumentCaptor<AdjustCommand> command = ArgumentCaptor.forClass(AdjustCommand.class);
        verify(adjustments).adjustIfCurrent(eq("long"), any(), command.capture(), anyInt(), eq(GradeAdjustmentOrigin.RETEST));
        assertThat(command.getValue().reason()).hasSize(2000);
    }

    @Test
    void anAttemptGradedByAPlanIsQueuedWithItsKindAndItsAICriteriaAreScoredAgainWhereNeeded() {
        when(retests.findCandidateRows(CHALLENGE, ORGANIZATION, NEW_TESTS)).thenReturn(List.of(
                row("planned", OLD_TESTS, "40.00", null, "GIT", "LLM", true, true)));

        RetestBatch batch = service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(null, REASON, "key-p", null, null));

        assertThat(batch.llmPolicy()).isEqualTo(RetestLlmPolicy.REINFER_CHANGED);
        assertThat(storedItems()).singleElement().satisfies(item -> {
            assertThat(item.gradingKind()).isEqualTo(RetestGradingKind.PLAN);
            assertThat(item.status()).isEqualTo(RetestItemStatus.QUEUED);
        });
    }

    @Test
    void askingTheAIEvaluatorAgainIsAcceptedForPlanAttemptsToo() {
        when(retests.findCandidateRows(CHALLENGE, ORGANIZATION, NEW_TESTS)).thenReturn(List.of(
                row("planned", OLD_TESTS, "40.00", null, "GIT", "LLM", true, true),
                row("engine", OLD_TESTS, "70.00", null, "GIT", "INTERNAL", false, false)));

        RetestBatch batch = service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(null, REASON, "key-r1",
                RetestLlmPolicy.REINFER_CHANGED, null));

        assertThat(batch.llmPolicy()).isEqualTo(RetestLlmPolicy.REINFER_CHANGED);
        verify(retests).insertBatch(batch);
    }

    @Test
    void anAttemptWaitingForItsAIReinferenceKeepsTheBatchFromBeingConfirmed() {
        RetestBatch batch = reinferenceBatch(null);
        RetestItemView plan = dispatchedPlan("planned", "50.00", RegradeStatus.COMPLETED);
        mockBatch(batch, plan);
        when(planGrader.assess(any(), eq(plan))).thenReturn(plan.withAi(new AiReinference(
                AiReinference.State.AWAITING_AUTHORIZATION, 3)));

        BatchView view = service.view(CHALLENGE, batch.batchId(), PROFESSOR);

        assertThat(view.summary().awaitingAi()).isEqualTo(1);
        assertThat(view.summary().aiCalls()).isEqualTo(3);
        assertThat(view.summary().finished()).isFalse();
        assertThatThrownBy(() -> service.confirm(CHALLENGE, batch.batchId(), PROFESSOR, null))
                .isInstanceOf(RegradeConflictException.class).hasMessageContaining("3 criteria");
        verify(adjustments, never()).adjustIfCurrent(any(), any(), any(), anyInt(), eq(GradeAdjustmentOrigin.RETEST));
    }

    @Test
    void authorizingStartsTheReinferenceOfEveryAttemptThatWaitsForIt() {
        RetestBatch batch = reinferenceBatch(null);
        RetestItemView waiting = dispatchedPlan("waiting", "50.00", RegradeStatus.COMPLETED);
        RetestItemView settled = dispatchedPlan("settled", "50.00", RegradeStatus.COMPLETED);
        mockBatch(batch, waiting, settled);
        when(planGrader.assess(any(), eq(waiting))).thenReturn(waiting.withAi(new AiReinference(
                AiReinference.State.AWAITING_AUTHORIZATION, 2)));
        when(planGrader.assess(any(), eq(settled))).thenReturn(settled.withAi(new AiReinference(
                AiReinference.State.RUNNING, 2)));
        when(planGrader.authorize(any(), eq(PROFESSOR))).thenReturn(true);

        service.authorizeAi(CHALLENGE, batch.batchId(), PROFESSOR);

        verify(planGrader, org.mockito.Mockito.times(1)).authorize(any(), eq(PROFESSOR));
        verify(planGrader).authorize(argThat(view -> "waiting".equals(view.item().attemptId())), eq(PROFESSOR));
    }

    @Test
    void authorizingIsRefusedForABatchThatKeepsTheScoresOrIsAlreadyConfirmed() {
        RetestBatch keeping = batch(null);
        mockBatch(keeping, dispatchedPlan("planned", "50.00", RegradeStatus.COMPLETED));

        assertThatThrownBy(() -> service.authorizeAi(CHALLENGE, keeping.batchId(), PROFESSOR))
                .isInstanceOf(RegradeConflictException.class);

        RetestBatch confirmed = reinferenceBatch(NOW);
        mockBatch(confirmed, dispatchedPlan("planned", "50.00", RegradeStatus.COMPLETED));
        assertThatThrownBy(() -> service.authorizeAi(CHALLENGE, confirmed.batchId(), PROFESSOR))
                .isInstanceOf(RegradeConflictException.class);
        verify(planGrader, never()).authorize(any(), any());
    }

    @Test
    void aReinferenceThatCouldNotFinishFailsItsAttemptWithItsOwnReasonAndDoesNotBlockTheBatch() {
        RetestBatch batch = reinferenceBatch(null);
        RetestItemView plan = dispatchedPlan("planned", "50.00", RegradeStatus.COMPLETED);
        mockBatch(batch, plan);
        when(planGrader.assess(any(), eq(plan))).thenReturn(plan.withAi(new AiReinference(
                AiReinference.State.UNAVAILABLE, 2)));

        service.confirm(CHALLENGE, batch.batchId(), PROFESSOR, null);

        verify(retests).moveWithDetail(eq(itemId("planned")), eq(RetestItemStatus.DISPATCHED),
                eq(RetestItemStatus.FAILED), eq(RetestReasonCode.AI_UNAVAILABLE), isNull(), anyString());
        verify(adjustments, never()).adjustIfCurrent(any(), any(), any(), anyInt(), eq(GradeAdjustmentOrigin.RETEST));
    }

    @Test
    void aReinferredGradeIsConfirmedLikeAnyOtherProposal() {
        RetestBatch batch = reinferenceBatch(null);
        RetestItemView plan = dispatchedPlan("planned", "50.00", RegradeStatus.COMPLETED);
        mockBatch(batch, plan);
        when(planGrader.assess(any(), eq(plan))).thenReturn(plan.withPlanQuality(new BigDecimal("95.00"))
                .withAi(new AiReinference(AiReinference.State.READY, 2)));
        grade("planned", "50.00", 1);
        UUID adjustment = UUID.randomUUID();
        when(adjustments.adjustIfCurrent(eq("planned"), eq(PROFESSOR), any(), anyInt(), eq(GradeAdjustmentOrigin.RETEST)))
                .thenReturn(adjustment("planned", adjustment));

        service.confirm(CHALLENGE, batch.batchId(), PROFESSOR, null);

        verify(retests).move(itemId("planned"), RetestItemStatus.DISPATCHED, RetestItemStatus.APPLIED, null,
                adjustment);
    }

    @Test
    void thePolicyAClientSendsIsIgnoredSoTheSameKeyStillReplaysTheBatch() {
        gradedAndCurrentAndAdjusted();
        RetestBatch first = service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(null, REASON, "key-h", null, null));
        when(retests.findBatchByKey(CHALLENGE, "key-h")).thenReturn(Optional.of(first));

        assertThat(first.llmPolicy()).isEqualTo(RetestLlmPolicy.REINFER_CHANGED);
        assertThat(service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(null, REASON, "key-h", RetestLlmPolicy.KEEP, null))).isEqualTo(first);
        assertThat(service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(null, REASON, "key-h", RetestLlmPolicy.REINFER_CHANGED, null))).isEqualTo(first);
    }

    @Test
    void aPlanAttemptTakesItsProposedGradeFromTheCriteriaOfItsPlanAndSettlesLikeAnyOther() {
        RetestBatch batch = batch(null);
        RetestItemView plan = dispatchedPlan("planned", "50.00", RegradeStatus.COMPLETED);
        mockBatch(batch, plan);
        when(planGrader.assess(any(), eq(plan))).thenReturn(plan.withPlanQuality(new BigDecimal("84.00")));
        grade("planned", "50.00", 1);
        UUID adjustment = UUID.randomUUID();
        when(adjustments.adjustIfCurrent(eq("planned"), eq(PROFESSOR), any(), anyInt(), eq(GradeAdjustmentOrigin.RETEST))).thenReturn(adjustment("planned", adjustment));

        BatchView view = service.view(CHALLENGE, batch.batchId(), PROFESSOR);

        assertThat(view.items().get(0).proposedQuality()).isEqualByComparingTo("84.00");
        assertThat(view.summary().ready()).isEqualTo(1);
        assertThat(view.summary().rising()).isEqualTo(1);

        service.confirm(CHALLENGE, batch.batchId(), PROFESSOR, null);

        ArgumentCaptor<AdjustCommand> command = ArgumentCaptor.forClass(AdjustCommand.class);
        verify(adjustments).adjustIfCurrent(eq("planned"), eq(PROFESSOR), command.capture(), anyInt(), eq(GradeAdjustmentOrigin.RETEST));
        assertThat(command.getValue().quality()).isEqualByComparingTo("84.00");
        verify(retests).move(itemId("planned"), RetestItemStatus.DISPATCHED, RetestItemStatus.APPLIED, null,
                adjustment);
    }

    @Test
    void aPlanRunWhoseGradeCannotBeComputedCountsAsFailedAndDoesNotBlockTheBatch() {
        RetestBatch batch = batch(null);
        RetestItemView plan = dispatchedPlan("planned", "50.00", RegradeStatus.COMPLETED);
        mockBatch(batch, plan);

        BatchView view = service.view(CHALLENGE, batch.batchId(), PROFESSOR);

        assertThat(view.summary().failed()).isEqualTo(1);
        assertThat(view.summary().running()).isZero();
        assertThat(view.summary().finished()).isTrue();

        service.confirm(CHALLENGE, batch.batchId(), PROFESSOR, null);

        verify(retests).moveWithDetail(eq(itemId("planned")), eq(RetestItemStatus.DISPATCHED),
                eq(RetestItemStatus.FAILED), eq(RetestReasonCode.RUN_FAILED), isNull(), anyString());
        verify(adjustments, never()).adjustIfCurrent(any(), any(), any(), anyInt(), eq(GradeAdjustmentOrigin.RETEST));
    }

    @Test
    void aPlanRunThatDoesNotCompileProposesZeroWithoutAskingForTheCriteria() {
        RetestBatch batch = batch(null);
        RetestItemView plan = dispatchedPlan("planned", "50.00", RegradeStatus.NO_COMPILE);
        mockBatch(batch, plan);

        BatchView view = service.view(CHALLENGE, batch.batchId(), PROFESSOR);

        assertThat(view.items().get(0).proposedQuality()).isEqualByComparingTo("0.00");
        assertThat(view.summary().noLongerCompiling()).isEqualTo(1);
        verify(planGrader, never()).grade(any(), any());
    }

    @Test
    void theBatchForAllTakesTheAttemptsWithAnotherRubricAndGradesThemWithTheCurrentOne() {
        when(retests.findCandidateRows(CHALLENGE, ORGANIZATION, NEW_TESTS)).thenReturn(List.of(
                new CandidateRow("tests", "s", "c", "c".repeat(40), "INTERNAL", false, "GIT", OLD_TESTS,
                        new BigDecimal("70.00"), null, null, false, null, false, false, false, false, null, null),
                new CandidateRow("rubric", "s", "c", "c".repeat(40), "INTERNAL", false, "GIT", NEW_TESTS,
                        new BigDecimal("60.00"), null, null, false, null, false, false, true, false, null, null),
                new CandidateRow("plan", "s", "c", "c".repeat(40), "INTERNAL", false, "GIT", NEW_TESTS,
                        new BigDecimal("60.00"), null, null, true, null, false, false, true, false, null, null)));

        assertThat(service.candidates(CHALLENGE, PROFESSOR)).extracting(RetestCandidate::attemptId,
                RetestCandidate::rubricOutdated).containsExactly(
                org.assertj.core.groups.Tuple.tuple("tests", false),
                org.assertj.core.groups.Tuple.tuple("rubric", true),
                org.assertj.core.groups.Tuple.tuple("plan", false));

        RetestBatch decided = service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(null, REASON, "key-p1",
                null, null));
        assertThat(decided.rubricMode()).isEqualTo(RetestRubricMode.CURRENT);
        assertThat(storedItems()).extracting(RetestItem::attemptId).containsExactly("tests", "rubric");
    }

    @Test
    void aBatchWhoseAttemptsAllKeepTheirRubricIsGradedWithThePinnedOne() {
        gradedAndCurrentAndAdjusted();

        RetestBatch batch = service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(null, REASON, "key-p2",
                null, RetestRubricMode.CURRENT));

        assertThat(batch.rubricMode()).isEqualTo(RetestRubricMode.PINNED);
    }

    @Test
    void asTheWorkerPassesItStartsTheReinferenceOnBehalfOfWhoAskedForTheBatch() {
        RetestBatch batch = new RetestBatch(UUID.randomUUID(), ORGANIZATION, CHALLENGE, NEW_TESTS, REASON, PROFESSOR,
                NOW, "key-ai", "hash", RetestLlmPolicy.REINFER_CHANGED, RetestRubricMode.PINNED, null, null);
        RetestItem item = new RetestItem(itemId("planned"), batch.batchId(), ORGANIZATION, "planned",
                RetestGradingKind.PLAN, RetestItemStatus.DISPATCHED, null, new BigDecimal("40.00"), 1,
                UUID.randomUUID(), null, null, null, false);
        RetestItemView awaiting = new RetestItemView(item, RegradeStatus.COMPLETED, null, null, null, null, null,
                new AiReinference(AiReinference.State.AWAITING_AUTHORIZATION, 2), null, 1, NOW);
        when(retests.findItems(batch.batchId())).thenReturn(List.of(awaiting));
        when(retests.findItemsDueForAiAuthorization(batch.batchId(), NOW)).thenReturn(Set.of(item.itemId()));
        when(planGrader.authorize(awaiting, PROFESSOR)).thenReturn(true);

        assertThat(service.authorizeOnBehalfOfRequester(batch)).isEqualTo(1);
        verify(planGrader).authorize(awaiting, PROFESSOR);
    }

    @Test
    void theWorkerBacksOffFromAnAttemptItCannotAuthorizeAndSkipsTheOnesNotDueYet() {
        RetestBatch batch = new RetestBatch(UUID.randomUUID(), ORGANIZATION, CHALLENGE, NEW_TESTS, REASON, PROFESSOR,
                NOW, "key-backoff", "hash", RetestLlmPolicy.REINFER_CHANGED, RetestRubricMode.PINNED, null, null);
        RetestItemView broken = awaitingPlan(batch, "broken");
        RetestItemView later = awaitingPlan(batch, "later");
        when(retests.findItems(batch.batchId())).thenReturn(List.of(broken, later));
        when(retests.findItemsDueForAiAuthorization(batch.batchId(), NOW))
                .thenReturn(Set.of(broken.item().itemId()));
        when(planGrader.authorize(broken, PROFESSOR)).thenReturn(false);
        when(retests.recordAiAuthorizationFailure(broken.item().itemId(), NOW)).thenReturn(1);

        assertThat(service.authorizeOnBehalfOfRequester(batch)).isZero();

        verify(retests).recordAiAuthorizationFailure(broken.item().itemId(), NOW);
        verify(planGrader, never()).authorize(later, PROFESSOR);
    }

    @Test
    void theWorkerReadsNothingWhenNoAttemptOfTheBatchIsDueAndTheProfessorCanStillAuthorizeByHand() {
        RetestBatch batch = reinferenceBatch(null);
        RetestItemView waiting = dispatchedPlan("waiting", "50.00", RegradeStatus.COMPLETED);
        mockBatch(batch, waiting);
        when(planGrader.assess(any(), eq(waiting))).thenReturn(waiting.withAi(new AiReinference(
                AiReinference.State.AWAITING_AUTHORIZATION, 2)));
        when(retests.findItemsDueForAiAuthorization(batch.batchId(), NOW)).thenReturn(Set.of());
        when(planGrader.authorize(any(), eq(PROFESSOR))).thenReturn(false);

        assertThat(service.authorizeOnBehalfOfRequester(batch)).isZero();
        verify(retests, never()).findItems(batch.batchId());

        service.authorizeAi(CHALLENGE, batch.batchId(), PROFESSOR);

        verify(planGrader).authorize(any(), eq(PROFESSOR));
        verify(retests, never()).recordAiAuthorizationFailure(any(), any());
    }

    private static RetestItemView awaitingPlan(RetestBatch batch, String attemptId) {
        RetestItem item = new RetestItem(itemId(attemptId), batch.batchId(), ORGANIZATION, attemptId,
                RetestGradingKind.PLAN, RetestItemStatus.DISPATCHED, null, new BigDecimal("40.00"), 1,
                UUID.randomUUID(), null, null, null, false);
        return new RetestItemView(item, RegradeStatus.COMPLETED, null, null, null, null, null,
                new AiReinference(AiReinference.State.AWAITING_AUTHORIZATION, 2), null, 1, NOW);
    }

    @Test
    void aBatchThatKeepsTheAIScoresOrIsConfirmedStartsNoReinference() {
        RetestBatch keeps = new RetestBatch(UUID.randomUUID(), ORGANIZATION, CHALLENGE, NEW_TESTS, REASON, PROFESSOR,
                NOW, "key-k", "hash", RetestLlmPolicy.KEEP, RetestRubricMode.PINNED, null, null);
        RetestBatch confirmed = new RetestBatch(UUID.randomUUID(), ORGANIZATION, CHALLENGE, NEW_TESTS, REASON,
                PROFESSOR, NOW, "key-c", "hash", RetestLlmPolicy.REINFER_CHANGED, RetestRubricMode.PINNED, PROFESSOR,
                NOW);

        assertThat(service.authorizeOnBehalfOfRequester(keeps)).isZero();
        assertThat(service.authorizeOnBehalfOfRequester(confirmed)).isZero();
        verify(retests, never()).findItems(any());
    }

    @Test
    void anAttemptGradedWithAnotherRubricIsGradedWithTheCurrentOneWithoutBeingAsked() {
        when(retests.findCandidateRows(CHALLENGE, ORGANIZATION, NEW_TESTS)).thenReturn(List.of(
                new CandidateRow("tests", "s", "c", "c".repeat(40), "INTERNAL", false, "GIT", OLD_TESTS,
                        new BigDecimal("70.00"), null, null, false, null, false, false, false, false, null, null),
                new CandidateRow("rubric", "s", "c", "c".repeat(40), "INTERNAL", false, "GIT", NEW_TESTS,
                        new BigDecimal("60.00"), null, null, false, null, false, false, true, false, null, null)));

        RetestBatch batch = service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(null, REASON, "key-c1",
                null, RetestRubricMode.PINNED));

        assertThat(batch.rubricMode()).isEqualTo(RetestRubricMode.CURRENT);
        assertThat(storedItems()).extracting(RetestItem::attemptId).containsExactly("tests", "rubric");
    }

    @Test
    void anAttemptWithNoGradeIsOfferedAFirstGradeOnlyWhereTheRemoteSandboxRuns() {
        when(retests.findCandidateRows(CHALLENGE, ORGANIZATION, NEW_TESTS)).thenReturn(List.of(
                withCorrection("fresh", null), withCorrection("failed", "ERROR"),
                withCorrection("evaluating", "PARTIAL")));

        assertThat(service.candidates(CHALLENGE, PROFESSOR)).extracting(RetestCandidate::attemptId,
                RetestCandidate::eligible, RetestCandidate::skipReason).containsExactly(
                org.assertj.core.groups.Tuple.tuple("fresh", false, RetestReasonCode.NOT_GRADED),
                org.assertj.core.groups.Tuple.tuple("failed", false, RetestReasonCode.NOT_GRADED),
                org.assertj.core.groups.Tuple.tuple("evaluating", false, RetestReasonCode.STILL_EVALUATING));

        retestChallenges.setFirstGradeStarter(mock(FirstGradeStarter.class));

        assertThat(service.candidates(CHALLENGE, PROFESSOR)).extracting(RetestCandidate::attemptId,
                RetestCandidate::gradingKind, RetestCandidate::eligible, RetestCandidate::skipReason,
                RetestCandidate::currentQuality).containsExactly(
                org.assertj.core.groups.Tuple.tuple("fresh", RetestGradingKind.FIRST, true, null, null),
                org.assertj.core.groups.Tuple.tuple("failed", RetestGradingKind.FIRST, true, null, null),
                org.assertj.core.groups.Tuple.tuple("evaluating", RetestGradingKind.ENGINE, false,
                        RetestReasonCode.STILL_EVALUATING, null));
    }

    @Test
    void aFirstGradeIsOfferedToPinnedPlanAttemptsButNotToUnpinnedLlmOrBaselineAttempts() {
        retestChallenges.setFirstGradeStarter(mock(FirstGradeStarter.class));
        when(retests.findCandidateRows(CHALLENGE, ORGANIZATION, NEW_TESTS)).thenReturn(List.of(
                new CandidateRow("plan", "s", "c", "c".repeat(40), "INTERNAL", false, "GIT", null, null, null, null, true, null, false, false, false, false, null, null),
                new CandidateRow("planLlm", "s", "c", "c".repeat(40), "LLM", false, "GIT", null, null, null, null, true, null, false, false, false, false, null, null),
                new CandidateRow("ai", "s", "c", "c".repeat(40), "LLM", false, "GIT", null, null, null, null, false, null, false, false, false, false, null, null),
                new CandidateRow("owned", "s", "c", "c".repeat(40), "INTERNAL", true, "GIT", null, null, null, null, false, null, false, false, false, false, null, null),
                new CandidateRow("inline", "s", "c", "c".repeat(40), "INTERNAL", false, "INLINE", null, null, null, null, false, null, false, false, false, false, null, null)));

        assertThat(service.candidates(CHALLENGE, PROFESSOR)).extracting(RetestCandidate::attemptId,
                RetestCandidate::eligible, RetestCandidate::skipReason).containsExactly(
                org.assertj.core.groups.Tuple.tuple("plan", true, null),
                org.assertj.core.groups.Tuple.tuple("planLlm", true, null),
                org.assertj.core.groups.Tuple.tuple("ai", false, RetestReasonCode.UNSUPPORTED_GRADING),
                org.assertj.core.groups.Tuple.tuple("owned", false, RetestReasonCode.UNSUPPORTED_GRADING),
                org.assertj.core.groups.Tuple.tuple("inline", false, RetestReasonCode.NOT_A_REPOSITORY_ATTEMPT));
    }

    @Test
    void theBatchForAllQueuesTheAttemptsWithNoGradeAsFirstGradesWithNoPreviousGrade() {
        retestChallenges.setFirstGradeStarter(mock(FirstGradeStarter.class));
        when(retests.findCandidateRows(CHALLENGE, ORGANIZATION, NEW_TESTS)).thenReturn(List.of(
                withCorrection("fresh", null), row("graded", OLD_TESTS, "70.00", null, "GIT", "INTERNAL", false,
                        false)));

        service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(null, REASON, "key-f", null, null));

        assertThat(storedItems()).extracting(RetestItem::attemptId, RetestItem::gradingKind,
                RetestItem::previousQuality, RetestItem::previousRevision).containsExactly(
                org.assertj.core.groups.Tuple.tuple("fresh", RetestGradingKind.FIRST, null, null),
                org.assertj.core.groups.Tuple.tuple("graded", RetestGradingKind.ENGINE, new BigDecimal("70.00"), 1));
    }

    @Test
    void confirmingASettledFirstGradeChangesNoGradeAndCountsItAsGraded() {
        RetestBatch batch = batch(null);
        mockBatch(batch, dispatchedFirst("fresh", "COMPLETED", "80.00"), dispatchedFirst("broken", "NO_COMPILE", null),
                dispatchedFirst("failed", "ERROR", null));

        BatchView view = service.view(CHALLENGE, batch.batchId(), PROFESSOR);

        assertThat(view.summary().firstGraded()).isEqualTo(2);
        assertThat(view.summary().failed()).isEqualTo(1);
        assertThat(view.summary().ready()).isZero();
        assertThat(view.summary().finished()).isTrue();

        service.confirm(CHALLENGE, batch.batchId(), PROFESSOR, Set.of("fresh"));

        verify(retests).move(itemId("fresh"), RetestItemStatus.DISPATCHED, RetestItemStatus.GRADED, null, null);
        verify(retests).move(itemId("broken"), RetestItemStatus.DISPATCHED, RetestItemStatus.GRADED, null, null);
        verify(retests).moveWithDetail(eq(itemId("failed")), eq(RetestItemStatus.DISPATCHED),
                eq(RetestItemStatus.FAILED), eq(RetestReasonCode.RUN_FAILED), isNull(), anyString());
        verify(adjustments, never()).adjustIfCurrent(any(), any(), any(), anyInt(), eq(GradeAdjustmentOrigin.RETEST));
        verify(retests).confirm(batch.batchId(), PROFESSOR, NOW);
    }

    @Test
    void aBatchWithACorrectionStillBeingEvaluatedIsNotFinished() {
        RetestBatch batch = batch(null);
        mockBatch(batch, dispatchedFirst("evaluating", "PARTIAL", null));

        BatchView view = service.view(CHALLENGE, batch.batchId(), PROFESSOR);

        assertThat(view.summary().running()).isEqualTo(1);
        assertThat(view.summary().finished()).isFalse();
        assertThatThrownBy(() -> service.confirm(CHALLENGE, batch.batchId(), PROFESSOR, null))
                .isInstanceOf(RegradeConflictException.class);
    }

    private static CandidateRow withCorrection(String id, String latestCorrectionStatus) {
        return new CandidateRow(id, "student", "cohort", "c".repeat(40), "INTERNAL", false, "GIT", null, null, null, null, false, latestCorrectionStatus, false, false, false, false, null, null);
    }

    private static RetestItemView dispatchedFirst(String attemptId, String correctionStatus, String quality) {
        RetestItem item = new RetestItem(itemId(attemptId), UUID.randomUUID(), ORGANIZATION, attemptId,
                RetestGradingKind.FIRST, RetestItemStatus.DISPATCHED, null, null, null, null, UUID.randomUUID(),
                null, null, false);
        return new RetestItemView(item, null, null, null, null, correctionStatus,
                quality == null ? null : new BigDecimal(quality), null);
    }

    @Test
    void aBugFixingAttemptNeedsTheBaselineOfTheNewTestsAndAnAbsentOneIsAskedForAndSkipped() {
        ChallengeTypeEntity type = mock(ChallengeTypeEntity.class);
        when(type.getId()).thenReturn("java-bug-fixing-v1");
        when(challenge.getChallengeType()).thenReturn(type);
        when(retests.findCandidateRows(CHALLENGE, ORGANIZATION, NEW_TESTS)).thenReturn(List.of(
                bugFix("ready", true), bugFix("missing", false),
                new CandidateRow("adjusted", "s", "c", "c".repeat(40), "INTERNAL", false, "GIT", OLD_TESTS, new BigDecimal("50.00"), 2, new BigDecimal("80.00"), false, null, false, false, false, false, null, null)));

        assertThat(service.candidates(CHALLENGE, PROFESSOR)).extracting(RetestCandidate::attemptId,
                RetestCandidate::eligible, RetestCandidate::skipReason).containsExactly(
                org.assertj.core.groups.Tuple.tuple("ready", true, null),
                org.assertj.core.groups.Tuple.tuple("missing", false, RetestReasonCode.BASELINE_NOT_READY),
                org.assertj.core.groups.Tuple.tuple("adjusted", false, RetestReasonCode.ADJUSTED_BY_PROFESSOR));

        service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(List.of("ready", "missing"), REASON, "key-b", null, null));

        verify(baselines).requestIfNeeded(challenge);
        assertThat(storedItems()).extracting(RetestItem::attemptId, RetestItem::status, RetestItem::reasonCode)
                .containsExactly(
                org.assertj.core.groups.Tuple.tuple("ready", RetestItemStatus.QUEUED, null),
                org.assertj.core.groups.Tuple.tuple("missing", RetestItemStatus.SKIPPED,
                        RetestReasonCode.BASELINE_NOT_READY));
    }

    @Test
    void aFailedItemGoesBackToTheQueueWithoutAskingForANewBatch() {
        RetestBatch batch = batch(null);
        RetestItemView failed = failedView("failed", RetestReasonCode.DISPATCH_FAILED);
        mockBatch(batch, failed);
        when(retests.requeue(failed.item().itemId())).thenReturn(true);

        service.retry(CHALLENGE, batch.batchId(), failed.item().attemptId(), PROFESSOR);

        verify(retests).requeue(failed.item().itemId());
    }

    @Test
    void aConfirmedBatchAndAnItemThatDidNotFailAreNotQueuedAgain() {
        RetestBatch confirmed = batch(NOW);
        RetestItemView failed = failedView("failed", RetestReasonCode.DISPATCH_FAILED);
        mockBatch(confirmed, failed);

        assertThatThrownBy(() -> service.retry(CHALLENGE, confirmed.batchId(), failed.item().attemptId(), PROFESSOR))
                .isInstanceOf(RegradeConflictException.class);
        verify(retests, never()).requeue(any());
    }

    @Test
    void anItemThatFailedForAReasonARetryCannotChangeStaysFailed() {
        RetestBatch batch = batch(null);
        RetestItemView conflict = failedView("closed", RetestReasonCode.COURSE_CLOSED);
        mockBatch(batch, conflict);

        assertThatThrownBy(() -> service.retry(CHALLENGE, batch.batchId(), conflict.item().attemptId(), PROFESSOR))
                .isInstanceOf(RegradeConflictException.class);
        verify(retests, never()).requeue(any());
    }

    @Test
    void aBugFixingAttemptWithNoGradeIsNeverOfferedAFirstGrade() {
        ChallengeTypeEntity type = mock(ChallengeTypeEntity.class);
        when(type.getId()).thenReturn("java-bug-fixing-v1");
        when(challenge.getChallengeType()).thenReturn(type);
        retestChallenges.setFirstGradeStarter(mock(FirstGradeStarter.class));
        when(retests.findCandidateRows(CHALLENGE, ORGANIZATION, NEW_TESTS)).thenReturn(List.of(withCorrection("fresh", null)));

        assertThat(service.candidates(CHALLENGE, PROFESSOR)).singleElement().satisfies(candidate -> {
            assertThat(candidate.eligible()).isFalse();
            assertThat(candidate.gradingKind()).isEqualTo(RetestGradingKind.ENGINE);
        });
    }

    private static CandidateRow bugFix(String id, boolean baselineReady) {
        return new CandidateRow(id, "student", "cohort", "c".repeat(40), "INTERNAL", false, "GIT", OLD_TESTS, new BigDecimal("70.00"), null, null, false, null, baselineReady, false, false, false, null, null);
    }

    @Test
    void thePlanCountsWhatARetestWouldRunWhichOnlyRunInTheSandboxAndTheMostAICallsItCouldTake() {
        publishedWithTests(NEW_TESTS);
        when(retests.findCandidateRows(CHALLENGE, ORGANIZATION, NEW_TESTS)).thenReturn(List.of(
                row("engine-a", OLD_TESTS, "70.00", null, "GIT", "INTERNAL", false, false),
                row("engine-b", OLD_TESTS, "60.00", null, "GIT", "INTERNAL", false, false),
                row("planned", OLD_TESTS, "40.00", null, "GIT", "LLM", true, true),
                row("current", NEW_TESTS, "50.00", null, "GIT", "INTERNAL", false, false),
                row("adjusted", OLD_TESTS, "50.00", 2, "GIT", "INTERNAL", false, false)));
        when(planGrader.maxAiCalls("planned")).thenReturn(6);

        var plan = service.plan(CHALLENGE, PROFESSOR);

        assertThat(plan.publishedRevision()).isEqualTo(2);
        assertThat(plan.outdated()).isEqualTo(3);
        assertThat(plan.sandboxOnly()).isEqualTo(2);
        assertThat(plan.mayNeedAi()).isEqualTo(1);
        assertThat(plan.maxAiCalls()).isEqualTo(6);
        assertThat(plan.skippedByReason()).containsOnly(
                java.util.Map.entry(RetestReasonCode.ADJUSTED_BY_PROFESSOR, 1));
        verify(retests, never()).insertBatch(any());
    }

    @Test
    void thePlanOffersNothingWhenTheChallengeHasNoTestsVersionToRunAgainst() {
        publishedWithTests("0".repeat(40));
        when(retests.findCandidateRows(any(), any(), any())).thenReturn(List.of(
                row("engine-a", OLD_TESTS, "70.00", null, "GIT", "INTERNAL", false, false),
                row("planned", OLD_TESTS, "40.00", null, "GIT", "LLM", true, true)));

        var plan = service.plan(CHALLENGE, PROFESSOR);

        assertThat(plan.publishedRevision()).isEqualTo(2);
        assertThat(plan.outdated()).isZero();
        assertThat(plan.sandboxOnly()).isZero();
        assertThat(plan.mayNeedAi()).isZero();
        assertThat(plan.maxAiCalls()).isZero();
        assertThat(plan.skippedByReason()).isEmpty();
        verify(planGrader, never()).maxAiCalls(any());
        assertThatThrownBy(() -> service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(null, REASON,
                "key-no-tests", null, null))).isInstanceOf(RegradeConflictException.class)
                .hasMessageContaining("no tests version");
    }

    @Test
    void thePlanOfAChallengeNeverPublishedHasNoRevisionAndTheCheapPlanDoesNotReadTheAIPlans() {
        when(retests.findCandidateRows(CHALLENGE, ORGANIZATION, NEW_TESTS)).thenReturn(List.of(
                row("planned", OLD_TESTS, "40.00", null, "GIT", "LLM", true, true)));

        var plan = service.plan(CHALLENGE, PROFESSOR);
        var cheap = service.planOf(challenge, service.candidates(CHALLENGE, PROFESSOR), false);

        assertThat(plan.publishedRevision()).isNull();
        assertThat(cheap.mayNeedAi()).isEqualTo(1);
        assertThat(cheap.maxAiCalls()).isZero();
        assertThatThrownBy(() -> service.plan(CHALLENGE, "someone-else"))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void askingWithoutAReasonWritesTheRevisionThatWasPublishedAndTheSameRequestStillReplays() {
        publishedWithTests(NEW_TESTS);
        gradedAndCurrentAndAdjusted();

        RetestBatch first = service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(null, null, "key-r", null, null));
        when(retests.findBatchByKey(CHALLENGE, "key-r")).thenReturn(Optional.of(first));
        RetestBatch again = service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(null, "  ", "key-r", null, null));

        assertThat(first.reason()).isEqualTo("Revision 2 published");
        assertThat(again).isEqualTo(first);
        verify(retests).insertBatch(any());
    }

    @Test
    void askingWithoutAReasonOfAChallengeNeverPublishedWritesThatItWasEdited() {
        gradedAndCurrentAndAdjusted();

        RetestBatch batch = service.request(CHALLENGE, PROFESSOR, new RetestRequestCommand(null, null, "key-e", null, null));

        assertThat(batch.reason()).isEqualTo("Challenge edited");
    }

    @Test
    void aReasonThatWasSentIsStillValidatedForItsLength() {
        assertInvalid(new RetestRequestCommand(null, "x".repeat(RetestRequestRules.MAX_REASON + 1), "key-l", null, null),
                "reason");
    }

    private void assertInvalid(RetestRequestCommand command, String... fields) {
        assertThatThrownBy(() -> service.request(CHALLENGE, PROFESSOR, command))
                .isInstanceOfSatisfying(RegradeValidationException.class, invalid ->
                        assertThat(invalid.issues()).extracting(FieldIssue::field).containsExactly(fields));
    }

    private void gradedAndCurrentAndAdjusted() {
        when(retests.findCandidateRows(CHALLENGE, ORGANIZATION, NEW_TESTS)).thenReturn(List.of(
                row("graded", OLD_TESTS, "70.00", null, "GIT", "INTERNAL", false, false),
                row("current", NEW_TESTS, "50.00", null, "GIT", "INTERNAL", false, false),
                row("adjusted", OLD_TESTS, "50.00", 2, "GIT", "INTERNAL", false, false)));
    }

    @SuppressWarnings("unchecked")
    private List<RetestItem> storedItems() {
        ArgumentCaptor<List<RetestItem>> items = ArgumentCaptor.forClass(List.class);
        verify(retests).insertItems(items.capture());
        return items.getValue();
    }

    private void mockBatch(RetestBatch batch, RetestItemView... items) {
        when(retests.findBatch(CHALLENGE, batch.batchId())).thenReturn(Optional.of(batch));
        when(retests.findItems(batch.batchId())).thenReturn(List.of(items));
    }

    private void grade(String attemptId, String quality, int revision) {
        when(adjustments.view(attemptId)).thenReturn(new GradeView(attemptId, revision, new BigDecimal(quality),
                null, List.of()));
    }

    private static GradeAdjustment adjustment(String attemptId, UUID id) {
        return new GradeAdjustment(id, attemptId, 2, null, BigDecimal.ONE, "reason", PROFESSOR, NOW, UUID.randomUUID(),
                null, GradeAdjustmentOrigin.MANUAL, null, false);
    }

    private static RetestBatch batch(Instant confirmedAt) {
        return new RetestBatch(UUID.randomUUID(), ORGANIZATION, CHALLENGE, NEW_TESTS, REASON, PROFESSOR, NOW, "key", "hash", RetestLlmPolicy.KEEP, RetestRubricMode.PINNED, confirmedAt == null ? null : PROFESSOR, confirmedAt);
    }

    private static CandidateRow row(String id, String testsUsed, String published, Integer adjustedRevision,
            String source, String evaluator, boolean planOwned, boolean planPinned) {
        return new CandidateRow(id, "student", "cohort", "c".repeat(40), evaluator, planOwned, source, testsUsed, published == null ? null : new BigDecimal(published), adjustedRevision, adjustedRevision == null ? null : new BigDecimal("80.00"), planPinned, null, false, false, false, false, null, null);
    }

    private static UUID itemId(String attemptId) {
        return UUID.nameUUIDFromBytes(attemptId.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static RetestItemView view(String attemptId, RetestItemStatus status, String previous, RegradeStatus run) {
        RetestItem item = new RetestItem(itemId(attemptId), UUID.randomUUID(), ORGANIZATION, attemptId, RetestGradingKind.ENGINE, status, null, previous == null ? null : new BigDecimal(previous), 1, null, null, null, null, false);
        return new RetestItemView(item, run, null, null, null, null, null, null);
    }

    private static RetestItemView settled(String attemptId, RetestItemStatus status, String previous, String quality) {
        RetestItem item = new RetestItem(itemId(attemptId), UUID.randomUUID(), ORGANIZATION, attemptId, RetestGradingKind.ENGINE, status, null, new BigDecimal(previous), 1, UUID.randomUUID(), null, null, null, false);
        return new RetestItemView(item, RegradeStatus.COMPLETED, new BigDecimal(quality), null, null, null, null,
                null);
    }

    private static RetestItemView failedView(String attemptId, RetestReasonCode reason) {
        RetestItem item = new RetestItem(itemId(attemptId), UUID.randomUUID(), ORGANIZATION, attemptId,
                RetestGradingKind.ENGINE, RetestItemStatus.FAILED, reason, new BigDecimal("50.00"), 1, null, null,
                null, null, false);
        return new RetestItemView(item, RegradeStatus.ERROR, null, null, null, null, null, null);
    }

    private static RetestBatch reinferenceBatch(Instant confirmedAt) {
        return new RetestBatch(UUID.randomUUID(), ORGANIZATION, CHALLENGE, NEW_TESTS, REASON, PROFESSOR, NOW, "key",
                "hash", RetestLlmPolicy.REINFER_CHANGED, RetestRubricMode.PINNED,
                confirmedAt == null ? null : PROFESSOR, confirmedAt);
    }

    private static RetestItemView dispatchedPlan(String attemptId, String previous, RegradeStatus run) {
        RetestItem item = new RetestItem(itemId(attemptId), UUID.randomUUID(), ORGANIZATION, attemptId, RetestGradingKind.PLAN, RetestItemStatus.DISPATCHED, null, new BigDecimal(previous), 1, UUID.randomUUID(), null, null, null, false);
        return new RetestItemView(item, run, null, null, null, null, null, null);
    }

    private static RetestItemView dispatched(String attemptId, String previous, RegradeStatus run, String quality) {
        RetestItem item = new RetestItem(itemId(attemptId), UUID.randomUUID(), ORGANIZATION, attemptId, RetestGradingKind.ENGINE, RetestItemStatus.DISPATCHED, null, new BigDecimal(previous), 1, UUID.randomUUID(), null, null, null, false);
        return new RetestItemView(item, run, quality == null ? null : new BigDecimal(quality), null, null, null, null, null);
    }

    private void inCohort(String teacher, TeachingRole role) {
        when(challenge.getCourseCohortId()).thenReturn(COHORT);
        when(teachingMemberships.teachingMembershipOf(COHORT, teacher))
                .thenReturn(Optional.of(new TeachingMembership(COHORT, teacher, role)));
    }
}
