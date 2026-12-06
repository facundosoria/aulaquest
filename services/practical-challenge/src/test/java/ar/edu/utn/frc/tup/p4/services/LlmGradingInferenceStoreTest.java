package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingScoreCalculator.CriterionScore;
import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelection;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferencePort;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRetentionProperties;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryAction;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPublicationSafetyPort;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingCodeComment;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.ExecutionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingFeedbackJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingFeedbackDraftJpaRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.show-sql=false"})
@Import({LlmGradingVersionService.class, LlmGradingPromptReviewService.class, LlmGradingPromptApprovalService.class,
        GradingPlanActivation.class, GradingPlanPromptApprovals.class,
        ChallengeAccessPolicy.class, RequestTeachingMemberships.class,
        LlmGradingInferenceStore.class, LlmGradingRetentionService.class,
        LlmGradingFeedbackService.class, GradingFeedbackPreparationService.class, GradingFeedbackOwnerService.class,
        LlmGradingRecoveryService.class, LlmGradingMotorListener.class,
        LlmGradingInferenceStoreTest.TimeConfiguration.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class LlmGradingInferenceStoreTest {

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort memberships;

    private static final String SHA = "a".repeat(40);
    @Autowired
    private LlmGradingInferenceStore store;
    @Autowired
    private LlmGradingVersionService versions;
    @Autowired
    private PracticalChallengeJpaRepository challenges;
    @Autowired
    private ExecutionJpaRepository executions;
    @Autowired
    private LlmGradingInferenceJpaRepository inferences;
    @Autowired
    private EntityManager em;
    @Autowired
    private PlatformTransactionManager manager;
    @Autowired
    private LlmGradingRetentionService retention;
    @Autowired
    private LlmGradingFeedbackService feedbackService;
    @Autowired
    private GradingFeedbackPreparationService preparation;
    @Autowired
    private LlmGradingFeedbackJpaRepository feedbackRepository;
    @Autowired
    private LlmGradingFeedbackDraftJpaRepository feedbackDrafts;
    @Autowired
    private TestSafety safety;
    @Autowired
    private LlmGradingRecoveryService recoveryService;
    @Autowired
    private ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository attempts;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher motor;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService gradeAdjustments;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingAiMetrics metrics;

    @BeforeEach
    void clearLedger() {
        safety.approve = true;
        safety.fail = false;
        safety.calls = 0;
        safety.approveComments = true;
        safety.afterAssessment = null;
        feedbackDrafts.deleteAllInBatch();
        new TransactionTemplate(manager).executeWithoutResult(transaction ->
                em.createNativeQuery("delete from llm_grading_feedback_revisions").executeUpdate());
        feedbackRepository.deleteAllInBatch();
        inferences.deleteAllInBatch();
    }

    @Test
    void reservesCompletePrivateInputAndExactPromptWithoutAnyExternalCall() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        var saved = store.reserve(request);

        assertThat(saved.state()).isEqualTo(GradingInferenceState.PREPARED);
        assertThat(saved.request()).isEqualTo(request);
        assertThat(saved.prompt().payloadHash()).isEqualTo(request.payloadHash());
        assertThat(saved.prompt().inputJson()).contains("PRIVATE_GUIDANCE", "source");
        assertThat(saved.dispatchCount()).isZero();
        assertThat(store.find(request.inferenceId())).isEqualTo(saved);
        assertThat(saved.toString()).doesNotContain("PRIVATE_GUIDANCE", "source");
    }

    @Test
    @SuppressWarnings("unchecked")
    void scheduledDispatchConsumesThePeerReceiptAndPublishesFeedbackAndMotorCompletion() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        completeThroughRecovery(request);
        var now = Instant.parse("2026-10-21T00:00:00Z");

        assertThat(store.find(request.inferenceId()).state()).isEqualTo(GradingInferenceState.COMPLETED);
        var publication = feedbackService.publishedForAttempt(request.selection().attemptId()).orElseThrow();
        assertThat(publication.grade()).isEqualByComparingTo("62.00");
        assertThat(recoveryService.claimDue(now, 10)).isEmpty();
        assertMotorBreakdown(request.selection().attemptId(), publication.grade());
    }

    @Test
    void preparationAndInitialDispatchScheduleCommitAtomicallyAndWireBytesNeverChange() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        var row = inferences.findById(request.inferenceId()).orElseThrow();
        assertThat(row.getRecoveryAction()).isEqualTo(GradingRecoveryAction.RETRY_DISPATCH);
        assertThat(row.getRecoveryActionAt()).isEqualTo(row.getCreatedAt());
        String body = "original UTF-8 ñ";
        String hash = ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingWireRequest.sha256(body);
        assertThat(store.retainWireRequest(request.inferenceId(), body, hash)).isEqualTo(body);
        assertThat(store.retainWireRequest(request.inferenceId(), "new deployment bytes", "different" )).isEqualTo(body);
        assertThat(store.wireRequest(request.inferenceId())).isEqualTo(body);
    }

    @Test
    void aPolicyWaitOfThePeerIsKeptWhileUncertainAndClearedByAnyOtherAnswer() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        var claim = store.claim(request.inferenceId()).orElseThrow();
        store.record(request.inferenceId(), claim.token(), new GradingInferencePort.Unknown(true));
        var until = Instant.parse("2026-11-09T12:00:00Z");

        store.recordReconciled(request.inferenceId(),
                new GradingInferencePort.Unknown(true, "TEACHER_KEY_UNAVAILABLE", until));
        var held = inferences.findById(request.inferenceId()).orElseThrow();
        assertThat(held.getState()).isEqualTo(GradingInferenceState.UNKNOWN);
        assertThat(held.getAiWaitReason()).isEqualTo("TEACHER_KEY_UNAVAILABLE");
        assertThat(held.getAiHoldUntil()).isEqualTo(until);

        store.recordReconciled(request.inferenceId(), new GradingInferencePort.Unknown(true));
        var released = inferences.findById(request.inferenceId()).orElseThrow();
        assertThat(released.getAiWaitReason()).isNull();
        assertThat(released.getAiHoldUntil()).isNull();
    }

    @Test
    void sameIdentityReplaysOriginalPromptWhileDifferentInputAndImplicitRegenerationAreRejected() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        var original = store.reserve(request);

        assertThat(store.reserve(request)).isEqualTo(original);
        var changedSubmission = new GradingInferenceRequest.Submission(request.submission().attemptId(), request.submission().challengeId(),
                "other-cohort", SHA, ProgrammingLanguage.JAVA, "statement", request.submission().files());
        assertThatThrownBy(() -> store.reserve(new GradingInferenceRequest(request.inferenceId(), request.selection(), changedSubmission,
                request.execution()))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> store.reserve(new GradingInferenceRequest(UUID.randomUUID(), request.selection(), request.submission(),
                request.execution()))).isInstanceOf(IllegalStateException.class);
        assertThat(store.find(request.inferenceId())).isEqualTo(original);
    }

    @Test
    void reservationCommitsEvenIfTheCallingTransactionRollsBack() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        new TransactionTemplate(manager).executeWithoutResult(transaction -> {
            store.reserve(request);
            transaction.setRollbackOnly();
        });

        assertThat(store.find(request.inferenceId()).state()).isEqualTo(GradingInferenceState.PREPARED);
    }

    @Test
    void dispatchClaimIsDurableAndNoDatabaseTransactionIsHeldDuringTheProviderDouble() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        var claim = store.claim(request.inferenceId()).orElseThrow();
        GradingInferencePort fake = retained -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(store.find(retained.inferenceId()).state()).isEqualTo(GradingInferenceState.DISPATCHING);
            assertThat(retained).isEqualTo(claim.snapshot().request());
            return completed(retained, "90");
        };
        var recorded = store.record(request.inferenceId(), claim.token(), fake.infer(claim.snapshot().request()));

        assertThat(recorded.state()).isEqualTo(GradingInferenceState.COMPLETED);
        assertThat(recorded.completed()).isEqualTo(completed(request, "90"));
        assertThat(recorded.dispatchCount()).isEqualTo(1);
        assertThat(store.claim(request.inferenceId())).isEmpty();
    }

    @Test
    void anAbandonedActiveClaimCannotBeAutomaticallyReclaimedOrGivenANewIdentity() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        var claim = store.claim(request.inferenceId()).orElseThrow();

        assertThat(store.claim(request.inferenceId())).isEmpty();
        var uncertain = store.record(request.inferenceId(), claim.token(), new GradingInferencePort.Unknown());
        assertThat(uncertain.state()).isEqualTo(GradingInferenceState.UNKNOWN);
        assertThat(store.claim(request.inferenceId())).isEmpty();
        assertThat(store.record(request.inferenceId(), claim.token(), completed(request, "90")).state())
                .isEqualTo(GradingInferenceState.COMPLETED);
    }

    @Test
    void knownNonDispatchCanRetryTheSameInputWithANewFenceButUnknownCannot() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        var first = store.claim(request.inferenceId()).orElseThrow();
        store.record(request.inferenceId(), first.token(), new GradingInferencePort.NotDispatched());
        var second = store.claim(request.inferenceId()).orElseThrow();

        assertThat(second.token()).isNotEqualTo(first.token());
        assertThat(second.snapshot().request()).isEqualTo(first.snapshot().request());
        assertThat(second.snapshot().prompt()).isEqualTo(first.snapshot().prompt());
        assertThat(second.snapshot().dispatchCount()).isEqualTo(2);
        assertThatThrownBy(() -> store.record(request.inferenceId(), first.token(), completed(request, "90")))
                .isInstanceOf(IllegalStateException.class);
        assertThat(store.find(request.inferenceId()).state()).isEqualTo(GradingInferenceState.DISPATCHING);
        assertThat(store.record(request.inferenceId(), second.token(), null).state()).isEqualTo(GradingInferenceState.UNKNOWN);
        assertThat(store.claim(request.inferenceId())).isEmpty();
    }

    @Test
    void duplicateCompletionIsIdempotentButConflictingOutputCannotReplaceTheReceipt() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        var claim = store.claim(request.inferenceId()).orElseThrow();
        var first = store.record(request.inferenceId(), claim.token(), completed(request, "90"));

        assertThat(store.record(request.inferenceId(), claim.token(), completed(request, "90"))).isEqualTo(first);
        assertThatThrownBy(() -> store.record(request.inferenceId(), claim.token(), completed(request, "80")))
                .isInstanceOf(IllegalStateException.class);
        assertThat(store.find(request.inferenceId())).isEqualTo(first);
        assertThat(store.record(request.inferenceId(), claim.token(), new GradingInferencePort.Unknown())).isEqualTo(first);
    }

    @Test
    void rejectedOutputRetainsOnlyASafeDiagnosticAndNeverTriggersAnotherDispatch() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        var claim = store.claim(request.inferenceId()).orElseThrow();
        var result = store.record(request.inferenceId(), claim.token(), completed(request, "101"));

        assertThat(result.state()).isEqualTo(GradingInferenceState.REJECTED);
        assertThat(result.outcomeCode()).isEqualTo("INVALID_RESPONSE");
        assertThat(result.completed()).isNull();
        assertThat(store.claim(request.inferenceId())).isEmpty();
        assertThatThrownBy(() -> store.record(request.inferenceId(), claim.token(), completed(request, "90")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void typedAdapterCannotPersistAnInvalidOptionalCommentOrChangeTheValidScores() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        var claim = store.claim(request.inferenceId()).orElseThrow();
        var scores = completed(request, "90");
        var output = new GradingInferencePort.Completed(scores.inferenceId(), scores.payloadHash(), scores.scores(), scores.summary(),
                List.of(new ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingCodeComment("code_quality", "Main.java", 999, 999,
                        "PRIVATE_INVALID_COMMENT")), 0);

        var retained = store.record(request.inferenceId(), claim.token(), output);
        assertThat(retained.state()).isEqualTo(GradingInferenceState.COMPLETED);
        assertThat(retained.completed().scores()).isEqualTo(scores.scores());
        assertThat(retained.completed().comments()).isEmpty();
        assertThat(retained.completed().discardedCommentCount()).isEqualTo(1);
        assertThat(inferences.findById(request.inferenceId()).orElseThrow().getOutcomeSnapshot())
                .doesNotContain("PRIVATE_INVALID_COMMENT");
    }

    @Test
    void cancellationBeforeDispatchStopsAllClaims() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);

        assertThat(store.cancel(request.inferenceId()).state()).isEqualTo(GradingInferenceState.CANCELLED);
        assertThat(store.claim(request.inferenceId())).isEmpty();
        assertThat(store.reserve(request).state()).isEqualTo(GradingInferenceState.CANCELLED);
    }

    @Test
    void cancellationWinsButALateValidReceiptIsStillRetainedPrivately() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        var claim = store.claim(request.inferenceId()).orElseThrow();
        store.cancel(request.inferenceId());
        var result = store.record(request.inferenceId(), claim.token(), completed(request, "90"));

        assertThat(result.state()).isEqualTo(GradingInferenceState.CANCELLED);
        assertThat(result.completed()).isEqualTo(completed(request, "90"));
        assertThat(store.claim(request.inferenceId())).isEmpty();
        assertThatThrownBy(() -> store.record(request.inferenceId(), claim.token(), completed(request, "80")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void reservationRequiresACompletedSubmissionExecutionNotATestOrWaitingRun() {
        var test = fixture(ExecutionType.TEST, ExecutionStatus.DONE);
        var pending = fixture(ExecutionType.SUBMIT, ExecutionStatus.WAITING);

        assertThatThrownBy(() -> store.reserve(test)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.reserve(pending)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void executionFromAnotherAttemptCannotBeSubstituted() {
        var first = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        var other = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        var mixed = new GradingInferenceRequest(first.inferenceId(), first.selection(), first.submission(), other.execution());

        assertThatThrownBy(() -> store.reserve(mixed)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void reservationBindsTheNewestFinishedExecutionWhenARunOwnsSeveral() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        var run = request.execution().sandboxExecutionId();
        var attempt = attempts.findById(request.submission().attemptId()).orElseThrow();
        var effective = executions.findAllBySandboxExecutionIdOrderByCreationDatetimeAsc(run).getFirst();
        executions.saveAndFlush(duplicateExecution(attempt, run, ExecutionStatus.WAITING,
                effective.getCreationDatetime().minusSeconds(60)));
        executions.saveAndFlush(duplicateExecution(attempt, run, ExecutionStatus.DONE,
                effective.getCreationDatetime().minusSeconds(30)));

        store.reserve(request);

        assertThat(inferences.findAll()).singleElement()
                .satisfies(row -> assertThat(row.getExecutionId()).isEqualTo(effective.getId()));
    }

    @Test
    void reservationNeverBindsAnExecutionOfAnotherAttemptThatSharesTheRunId() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        var foreign = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        var run = request.execution().sandboxExecutionId();
        var effective = executions.findAllBySandboxExecutionIdOrderByCreationDatetimeAsc(run).getFirst();
        var foreignAttempt = attempts.findById(foreign.submission().attemptId()).orElseThrow();
        executions.saveAndFlush(duplicateExecution(foreignAttempt, run, ExecutionStatus.DONE,
                effective.getCreationDatetime().plusSeconds(60)));

        store.reserve(request);

        assertThat(inferences.findAll()).singleElement()
                .satisfies(row -> assertThat(row.getExecutionId()).isEqualTo(effective.getId()));
    }

    @Test
    void mutatedRubricContentCannotMasqueradeAsThePinnedVersion() {
        var original = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        var old = original.selection().rubric();
        var changed = new ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubricVersion(old.versionId(), old.challengeId(), old.version(),
                old.promptTemplateVersion(), new GradingRubric(old.rubric().criteria(), List.of()));
        var fake = new GradingInferenceRequest(original.inferenceId(), new RepositoryGradingSelection(original.selection().attemptId(),
                original.selection().challengeId(), RepositoryGradingSelection.Mode.LLM, changed), original.submission(), original.execution());

        assertThatThrownBy(() -> store.reserve(fake)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void realConcurrentReservationsOfTheSameIdentityReplayOneCommittedInput() throws Exception {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> { start.await(); return store.reserve(request); });
            var second = workers.submit(() -> { start.await(); return store.reserve(request); });
            start.countDown();

            assertThat(first.get(15, TimeUnit.SECONDS)).isEqualTo(second.get(15, TimeUnit.SECONDS));
        }
    }

    @Test
    void realConcurrentClaimsHaveExactlyOneWinner() throws Exception {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> { start.await(); return store.claim(request.inferenceId()); });
            var second = workers.submit(() -> { start.await(); return store.claim(request.inferenceId()); });
            start.countDown();
            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
                    .filteredOn(java.util.Optional::isPresent).hasSize(1);
            assertThat(store.find(request.inferenceId()).dispatchCount()).isEqualTo(1);
        }
    }

    @Test
    void cancellationAndCompletionRacePreservesCancellationAndTheLateReceipt() throws Exception {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        var claim = store.claim(request.inferenceId()).orElseThrow();
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var cancel = workers.submit(() -> { start.await(); return store.cancel(request.inferenceId()); });
            var complete = workers.submit(() -> { start.await(); return store.record(request.inferenceId(), claim.token(), completed(request, "90")); });
            start.countDown();
            cancel.get(15, TimeUnit.SECONDS);
            complete.get(15, TimeUnit.SECONDS);
        }

        var retained = store.find(request.inferenceId());
        assertThat(retained.state()).isEqualTo(GradingInferenceState.CANCELLED);
        assertThat(retained.completed()).isEqualTo(completed(request, "90"));
    }

    @Test
    void changedCommitCannotBeReservedAgainstTheSubmittedAttempt() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        var source = request.submission();
        var changed = new GradingInferenceRequest.Submission(source.attemptId(), source.challengeId(), source.courseCohortId(),
                "b".repeat(40), source.language(), source.statement(), source.files());

        assertThatThrownBy(() -> store.reserve(new GradingInferenceRequest(request.inferenceId(), request.selection(), changed,
                request.execution()))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void assignedInferenceIdentityUsesInsertRatherThanMergingAnExistingClaim() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        store.claim(request.inferenceId()).orElseThrow();
        var execution = executions.findBySandboxExecutionId(request.execution().sandboxExecutionId()).orElseThrow();
        var duplicate = new ar.edu.utn.frc.tup.p4.entities.LlmGradingInferenceEntity(request, execution.getId(),
                new ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceSnapshotCodec().encode(request),
                new ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPromptRenderer().render(request), Instant.now());

        assertThat(duplicate.isNew()).isTrue();
        assertThatThrownBy(() -> inferences.saveAndFlush(duplicate))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(store.find(request.inferenceId()).state()).isEqualTo(GradingInferenceState.DISPATCHING);
        assertThat(store.find(request.inferenceId()).dispatchCount()).isEqualTo(1);
    }

    @Test
    void corruptedRetainedInputOrOutcomeFailsClosedWithoutEchoingPrivateContent() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        var claim = store.claim(request.inferenceId()).orElseThrow();
        store.record(request.inferenceId(), claim.token(), completed(request, "90"));
        new TransactionTemplate(manager).executeWithoutResult(transaction -> em.createNativeQuery(
                "update llm_grading_inferences set outcome_snapshot='PRIVATE_CORRUPTED_OUTPUT' where inference_id=:id")
                .setParameter("id", request.inferenceId()).executeUpdate());

        assertThatThrownBy(() -> store.find(request.inferenceId())).isInstanceOf(IllegalStateException.class)
                .hasMessage("The retained grading inference outcome is invalid").hasNoCause();

        new TransactionTemplate(manager).executeWithoutResult(transaction -> em.createNativeQuery(
                "update llm_grading_inferences set input_snapshot='PRIVATE_CORRUPTED_INPUT' where inference_id=:id")
                .setParameter("id", request.inferenceId()).executeUpdate());
        assertThatThrownBy(() -> store.find(request.inferenceId())).isInstanceOf(IllegalStateException.class)
                .hasMessage("The retained grading inference input is invalid").hasNoCause();
    }

    @Test
    void recoveryOfAnInterruptedDispatchPreservesItsFenceAndNeverEnablesAnotherClaim() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        var initial = store.reserve(request);
        var claim = store.claim(request.inferenceId()).orElseThrow();

        assertThat(store.recoverInterruptedDispatch(request.inferenceId(), initial.updatedAt()).state())
                .isEqualTo(GradingInferenceState.DISPATCHING);
        assertThat(store.recoverInterruptedDispatch(request.inferenceId(), initial.updatedAt().plusSeconds(1)).state())
                .isEqualTo(GradingInferenceState.UNKNOWN);
        assertThat(store.claim(request.inferenceId())).isEmpty();
        assertThat(store.record(request.inferenceId(), claim.token(), completed(request, "90")).state())
                .isEqualTo(GradingInferenceState.COMPLETED);
        assertThat(store.recoverInterruptedDispatch(request.inferenceId(), initial.updatedAt().plusSeconds(1)).state())
                .isEqualTo(GradingInferenceState.COMPLETED);
        assertThatThrownBy(() -> store.recoverInterruptedDispatch(request.inferenceId(), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void erasesOnlyPrivatePayloadAtThirtyDaysWhileKeepingAuditAndBlockingReplays() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        var claim = store.claim(request.inferenceId()).orElseThrow();
        store.record(request.inferenceId(), claim.token(), completed(request, "90"));
        var now = Instant.parse("2026-10-21T00:00:00Z");
        boundary(request, now.minusSeconds(30L * 86400), false);

        assertThat(retention.eraseExpiredBatch()).isEqualTo(1);
        assertThat(retention.eraseExpiredBatch()).isZero();
        var row = inferences.findById(request.inferenceId()).orElseThrow();
        assertThat(row.getPayloadErasedAt()).isEqualTo(now);
        assertThat(row.getInputSnapshot()).isNull();
        assertThat(row.getSystemInstructions()).isNull();
        assertThat(row.getPromptInputJson()).isNull();
        assertThat(row.getOutputSchemaJson()).isNull();
        assertThat(row.getOutcomeSnapshot()).isNull();
        assertThat(row.getPayloadHash()).isEqualTo(request.payloadHash());
        assertThat(row.getLlmGradingVersionId()).isEqualTo(request.selection().rubric().versionId());
        assertThat(row.getState()).isEqualTo(GradingInferenceState.COMPLETED);
        assertThat(executions.findBySandboxExecutionId(request.execution().sandboxExecutionId())).isPresent();
        assertThat(store.claim(request.inferenceId())).isEmpty();
        assertThatThrownBy(() -> store.reserve(request)).hasMessage("The private inference payload has been erased");
        assertThatThrownBy(() -> store.find(request.inferenceId())).hasMessage("The private inference payload has been erased");
        assertThatThrownBy(() -> store.record(request.inferenceId(), claim.token(), completed(request, "90")))
                .hasMessage("The private inference payload has been erased");
        new TransactionTemplate(manager).executeWithoutResult(transaction ->
                assertThat(retention.recordCorrectionBoundary(request.inferenceId(), null, true)).isFalse());
        assertThat(inferences.findById(request.inferenceId()).orElseThrow().getInputSnapshot()).isNull();
    }

    @Test
    void completionAloneNeverStartsRetentionAndYoungFinalCorrectionsAreProtected() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        var claim = store.claim(request.inferenceId()).orElseThrow();
        store.record(request.inferenceId(), claim.token(), completed(request, "90"));
        assertThat(retention.eraseExpiredBatch()).isZero();
        boundary(request, Instant.parse("2026-09-21T00:00:01Z"), false);
        assertThat(retention.eraseExpiredBatch()).isZero();
        assertThat(store.find(request.inferenceId()).completed()).isNotNull();
    }

    @Test
    void holdsAndReopenedCorrectionsProtectPayloadAndRestartRetentionOnNewFinality() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        var claim = store.claim(request.inferenceId()).orElseThrow();
        store.record(request.inferenceId(), claim.token(), completed(request, "90"));
        boundary(request, Instant.parse("2026-09-01T00:00:00Z"), true);
        assertThat(retention.eraseExpiredBatch()).isZero();
        boundary(request, null, true);
        assertThat(retention.eraseExpiredBatch()).isZero();
        boundary(request, Instant.parse("2026-10-21T00:00:00Z"), false);
        assertThat(retention.eraseExpiredBatch()).isZero();
    }

    @Test
    void pendingUnknownAndCancelledWorkAreNeverAgePurged() {
        for (int mode = 0; mode < 3; mode++) {
            var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
            store.reserve(request);
            if (mode > 0) {
                var claim = store.claim(request.inferenceId()).orElseThrow();
                store.record(request.inferenceId(), claim.token(), new GradingInferencePort.Unknown());
                if (mode == 2) {
                    store.cancel(request.inferenceId());
                }
            }
            boundary(request, Instant.parse("2026-09-01T00:00:00Z"), false);
        }
        assertThat(retention.eraseExpiredBatch()).isZero();
    }

    @Test
    void atomicErasureRechecksHoldEvenIfTheCandidateWasAlreadySelected() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        var claim = store.claim(request.inferenceId()).orElseThrow();
        store.record(request.inferenceId(), claim.token(), completed(request, "90"));
        boundary(request, Instant.parse("2026-09-01T00:00:00Z"), false);
        var cutoff = Instant.parse("2026-09-21T00:00:00Z");
        assertThat(inferences.findRetentionCandidates(cutoff, org.springframework.data.domain.PageRequest.of(0, 1)))
                .containsExactly(request.inferenceId());
        boundary(request, null, true);
        new TransactionTemplate(manager).executeWithoutResult(transaction ->
                assertThat(inferences.eraseRetainedPayload(request.inferenceId(), cutoff,
                        Instant.parse("2026-10-21T00:00:00Z"))).isZero());
        assertThat(store.find(request.inferenceId()).request()).isEqualTo(request);
    }

    @Test
    void lifecycleBoundaryRequiresAnAuthoritativeTransactionAndRejectsFutureFinality() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        assertThatThrownBy(() -> retention.recordCorrectionBoundary(request.inferenceId(), null, true))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
        assertThatThrownBy(() -> boundary(request, Instant.parse("2026-10-22T00:00:00Z"), false))
                .isInstanceOf(IllegalArgumentException.class);
        new TransactionTemplate(manager).executeWithoutResult(transaction -> {
            retention.recordCorrectionBoundary(request.inferenceId(), null, true);
            transaction.setRollbackOnly();
        });
        assertThat(inferences.findById(request.inferenceId()).orElseThrow().isRetentionHold()).isFalse();
    }

    @Test
    void aConcurrentCommittedReviewHoldWinsAgainstAnErasureWaitingOnTheRow() throws Exception {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        var claim = store.claim(request.inferenceId()).orElseThrow();
        store.record(request.inferenceId(), claim.token(), completed(request, "90"));
        boundary(request, Instant.parse("2026-09-01T00:00:00Z"), false);
        var held = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var erasing = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var review = workers.submit(() -> new TransactionTemplate(manager).executeWithoutResult(transaction -> {
                retention.recordCorrectionBoundary(request.inferenceId(), null, true);
                held.countDown();
                try {
                    if (!release.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Test review transaction timed out");
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Test review transaction interrupted");
                }
            }));
            assertThat(held.await(10, TimeUnit.SECONDS)).isTrue();
            var erase = workers.submit(() -> new TransactionTemplate(manager).execute(transaction -> {
                erasing.countDown();
                return inferences.eraseRetainedPayload(request.inferenceId(), Instant.parse("2026-09-21T00:00:00Z"),
                        Instant.parse("2026-10-21T00:00:00Z"));
            }));
            try {
                assertThat(erasing.await(10, TimeUnit.SECONDS)).isTrue();
            } finally {
                release.countDown();
            }
            review.get(15, TimeUnit.SECONDS);
            assertThat(erase.get(15, TimeUnit.SECONDS)).isZero();
        } finally {
            release.countDown();
        }
        assertThat(store.find(request.inferenceId()).request()).isEqualTo(request);
    }

    @Test
    void cleanupIsBoundedAndMultipleWorkersCannotEraseTheSamePayloadTwice() throws Exception {
        for (int i = 0; i < 3; i++) {
            var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
            store.reserve(request);
            var claim = store.claim(request.inferenceId()).orElseThrow();
            store.record(request.inferenceId(), claim.token(), completed(request, "90"));
            boundary(request, Instant.parse("2026-09-01T00:00:00Z"), false);
        }
        // Test configuration intentionally limits each batch to one row.
        assertThat(retention.eraseExpiredBatch()).isEqualTo(1);
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> { start.await(); return retention.eraseExpiredBatch(); });
            var second = workers.submit(() -> { start.await(); return retention.eraseExpiredBatch(); });
            start.countDown();
            assertThat(first.get(15, TimeUnit.SECONDS) + second.get(15, TimeUnit.SECONDS)).isBetween(1, 2);
        }
        while (retention.eraseExpiredBatch() > 0) {
            // Drain remaining bounded work without assuming worker timing.
        }
        assertThat(inferences.findAll()).allSatisfy(row -> assertThat(row.getPayloadErasedAt()).isNotNull());
    }

    private void boundary(GradingInferenceRequest request, Instant finalizedAt, boolean hold) {
        new TransactionTemplate(manager).executeWithoutResult(transaction ->
                retention.recordCorrectionBoundary(request.inferenceId(), finalizedAt, hold));
    }

    @Test
    void academicPublicationAndRetentionFinalityCommitTogetherAndReplayNeverCallsSafetyAgain() {
        var request = completedFeedbackRequest();
        var publication = feedbackService.publishAutomatic(request.inferenceId());
        assertThat(publication.grade()).isEqualByComparingTo("62.00");
        assertThat(publication.content().comments()).hasSize(1);
        assertThat(publication.revision()).isEqualTo(1);
        assertThat(publication.teacherModified()).isFalse();
        assertThat(inferences.findById(request.inferenceId()).orElseThrow().getCorrectionFinalizedAt())
                .isEqualTo(publication.publishedAt());
        assertThat(feedbackService.publishAutomatic(request.inferenceId())).isEqualTo(publication);
        assertThat(safety.calls).isEqualTo(1);
        assertMotorBreakdown(request.selection().attemptId(), publication.grade());
    }

    /** Completes the request through the recovery handler with a high LLM score (50 and 90). */
    @SuppressWarnings("unchecked")
    private void completeThroughRecovery(GradingInferenceRequest request) {
        var peer = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport.class);
        org.springframework.beans.factory.ObjectProvider<ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport> provider =
                org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class);
        org.mockito.Mockito.when(provider.getIfAvailable()).thenReturn(peer);
        org.mockito.Mockito.when(peer.post(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any())).thenAnswer(call -> {
                    assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                    var body = tools.jackson.databind.json.JsonMapper.builder().build().createObjectNode();
                    body.put("contract_version", 1).put("inference_id", request.inferenceId().toString())
                            .put("status", "COMPLETED").put("request_sha256",
                                    ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingWireRequest.sha256(call.getArgument(2)));
                    body.putObject("output").put("schema_valid", true).put("raw_text", """
                            {"criteria":[
                              {"criterion_id":"functional_correctness","score":50,"feedback":"Review the cases.",
                               "scoring_guidance":"Pass every functional requirement and the boundary cases."},
                              {"criterion_id":"code_quality","score":90,"feedback":"Review the names.",
                               "scoring_guidance":"Use clear, descriptive identifiers across all classes."}],
                             "comments":[],
                             "summary":"Revisit the requirements."}
                            """);
                    return new ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport.Response(200, body.toString(), null);
                });
        var now = Instant.parse("2026-10-21T00:00:00Z");
        var handler = new DefaultGradingRecoveryHandler(store, recoveryService, provider,
                new ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingWireResponseReader(),
                new ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryProperties(
                        java.time.Duration.ofHours(6), java.time.Duration.ofHours(6), java.time.Duration.ofHours(24),
                        java.time.Duration.ofSeconds(15), java.time.Duration.ofSeconds(60),
                        java.time.Duration.ofMinutes(10)),
                Clock.fixed(now, ZoneOffset.UTC), feedbackService, org.mockito.Mockito.mock(GradingPlanLlmAcceptanceService.class),
                org.mockito.Mockito.mock(GradingInferenceRetryService.class),
                new ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceLimitsProperties(240000, 8192));

        handler.handle(recoveryService.claimDue(now, 10).getFirst());
    }

    /**
     * The gate is recorded on the evidence correction only for bug-fixing and refactoring attempts, and the publication
     * reads that record without knowing the type, so one failed record stands for both types.
     */
    @Test
    void aFailedTypeGateKeepsTheStandaloneLlmGradeAtZeroWhateverTheModelScores() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        recordEvidenceCorrection(request.selection().attemptId(), false);

        completeThroughRecovery(request);

        var publication = feedbackService.publishedForAttempt(request.selection().attemptId()).orElseThrow();
        assertThat(publication.grade()).isEqualByComparingTo("0.00");
        var criteria = org.mockito.ArgumentCaptor.forClass(java.util.List.class);
        // The failed condition travels as the veto overload, never as the legacy announcement without the fact.
        org.mockito.Mockito.verify(motor, org.mockito.Mockito.times(1)).publishVetoed(
                org.mockito.ArgumentMatchers.eq(request.selection().attemptId()),
                org.mockito.ArgumentMatchers.eq(ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus.COMPLETED),
                org.mockito.ArgumentMatchers.eq(publication.grade()), org.mockito.ArgumentMatchers.isNull(),
                criteria.capture());
        org.mockito.Mockito.verify(motor, org.mockito.Mockito.never()).publish(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.<java.util.List>any());
        java.util.List<ar.edu.utn.frc.tup.p4.events.kafka.CorrectedCriterion> breakdown = criteria.getValue();
        assertThat(breakdown).hasSize(2).allSatisfy(value -> assertThat(value.score()).isEqualByComparingTo("0"));
    }

    @Test
    void aHeldOrUnrecordedTypeGateLeavesTheStandaloneLlmGradeUntouched() {
        for (Boolean gate : java.util.Arrays.asList(Boolean.TRUE, null)) {
            clearLedger();
            org.mockito.Mockito.clearInvocations(motor);
            var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
            store.reserve(request);
            if (gate != null) {
                recordEvidenceCorrection(request.selection().attemptId(), gate);
            }

            completeThroughRecovery(request);

            var publication = feedbackService.publishedForAttempt(request.selection().attemptId()).orElseThrow();
            assertThat(publication.grade()).as("gate " + gate).isEqualByComparingTo("62.00");
            assertMotorBreakdown(request.selection().attemptId(), publication.grade());
        }
    }

    private void recordEvidenceCorrection(String attemptId, boolean gateMet) {
        new TransactionTemplate(manager).executeWithoutResult(transaction -> {
            var attempt = em.find(AttemptEntity.class, attemptId);
            var profile = ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity.builder().name("gate-test").version(1)
                    .language(ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVA).active(true).build();
            em.persist(profile);
            var correction = ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity.builder().attempt(attempt)
                    .evaluationProfile(profile).profileVersion(profile.getVersion()).engineVersion("1")
                    .status(ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus.COMPLETED)
                    .quality(new BigDecimal("100.00")).suggestedVerdict("PASSED").feedback("evidence")
                    .creationDatetime(Instant.now()).build();
            correction.markEvidenceOnly();
            correction.applyTypeGate(gateMet);
            em.persist(correction);
        });
    }

    /**
     * Motor receives the grade once, together with the pinned rubric breakdown it recalculates from:
     * the default rubric's 70/30 weights, the model's 50/90 scores and the rubric labels.
     */
    @SuppressWarnings("unchecked")
    private void assertMotorBreakdown(String attemptId, java.math.BigDecimal grade) {
        var criteria = org.mockito.ArgumentCaptor.forClass(java.util.List.class);
        org.mockito.Mockito.verify(motor, org.mockito.Mockito.times(1)).publish(
                org.mockito.ArgumentMatchers.eq(attemptId),
                org.mockito.ArgumentMatchers.eq(ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus.COMPLETED),
                org.mockito.ArgumentMatchers.eq(grade), org.mockito.ArgumentMatchers.isNull(), criteria.capture());
        java.util.List<ar.edu.utn.frc.tup.p4.events.kafka.CorrectedCriterion> breakdown = criteria.getValue();
        assertThat(breakdown).extracting(ar.edu.utn.frc.tup.p4.events.kafka.CorrectedCriterion::criterionId,
                ar.edu.utn.frc.tup.p4.events.kafka.CorrectedCriterion::label)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("functional_correctness", "Functional correctness"),
                        org.assertj.core.groups.Tuple.tuple("code_quality", "Code quality"));
        assertThat(breakdown.get(0).weight()).isEqualByComparingTo("70");
        assertThat(breakdown.get(0).score()).isEqualByComparingTo("50");
        assertThat(breakdown.get(1).weight()).isEqualByComparingTo("30");
        assertThat(breakdown.get(1).score()).isEqualByComparingTo("90");
    }

    @Test
    void completedComponentAloneDoesNotPublishFeedbackMotorCompletionOrRetentionFinality() {
        var request = completedFeedbackRequest();

        assertThat(store.find(request.inferenceId()).state()).isEqualTo(GradingInferenceState.COMPLETED);
        assertThat(feedbackService.publishedForAttempt(request.selection().attemptId())).isEmpty();
        assertThat(inferences.findById(request.inferenceId()).orElseThrow().getCorrectionFinalizedAt()).isNull();
        assertThat(safety.calls).isZero();
        org.mockito.Mockito.verifyNoInteractions(motor);
    }

    @Test
    void safePreparationDoesNotWriteAcademicFeedbackAuditMotorDeliveryOrRetentionFinality() {
        var request = completedFeedbackRequest();
        var prepared = preparation.prepare(store.find(request.inferenceId()));

        assertThat(prepared.grade().grade()).isEqualByComparingTo("62.00");
        assertThat(prepared.content().comments()).hasSize(1);
        assertThat(prepared.assessment().coreApproved()).isTrue();
        assertThat(prepared.toString()).doesNotContain("Summary", "PRIVATE_GUIDANCE");
        assertThat(safety.calls).isEqualTo(1);
        assertThat(feedbackService.publishedForAttempt(request.selection().attemptId())).isEmpty();
        assertThat(inferences.findById(request.inferenceId()).orElseThrow().getCorrectionFinalizedAt()).isNull();
        Long revisions = new TransactionTemplate(manager).execute(transaction ->
                (Long) em.createQuery("select count(r) from LlmGradingFeedbackRevisionEntity r").getSingleResult());
        assertThat(revisions).isZero();
        org.mockito.Mockito.verifyNoInteractions(motor);
    }

    @Test
    void safePreparationCannotRunUnderDatabaseLocksOrSkipIndependentSafetyReview() {
        var request = completedFeedbackRequest();
        var retained = store.find(request.inferenceId());
        assertThatThrownBy(() -> new TransactionTemplate(manager).executeWithoutResult(status -> preparation.prepare(retained)))
                .isInstanceOf(org.springframework.transaction.IllegalTransactionStateException.class);
        assertThat(safety.calls).isZero();

        safety.approve = false;
        assertThatThrownBy(() -> preparation.prepare(retained))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException.class);
        assertThat(safety.calls).isEqualTo(1);
        assertThat(feedbackService.publishedForAttempt(request.selection().attemptId())).isEmpty();
        assertThat(inferences.findById(request.inferenceId()).orElseThrow().getCorrectionFinalizedAt()).isNull();
        org.mockito.Mockito.verifyNoInteractions(motor);
    }

    @Test
    void anOriginalPlanPinDefensivelyRejectsTheLegacyLlmSubtotalPublicationPath() {
        var request = completedFeedbackRequest();
        new TransactionTemplate(manager).executeWithoutResult(transaction -> {
            UUID version = UUID.randomUUID();
            em.persist(new ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity(version,
                    request.selection().challengeId(), 1, "{}", "a".repeat(64), "teacher", "test-policy"));
            em.persist(new ar.edu.utn.frc.tup.p4.entities.GradingPlanAttemptPinEntity(request.selection().attemptId(),
                    request.selection().challengeId(), version));
        });

        assertThatThrownBy(() -> feedbackService.publishAutomatic(request.inferenceId()))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException.class);
        assertThat(feedbackService.publishedForAttempt(request.selection().attemptId())).isEmpty();
        assertThat(inferences.findById(request.inferenceId()).orElseThrow().getCorrectionFinalizedAt()).isNull();
        assertThat(safety.calls).isZero();
        org.mockito.Mockito.verifyNoInteractions(motor);
    }

    @Test
    void unfinishedInferenceCannotStartSafetyReviewPublicationOrRetention() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);

        assertThatThrownBy(() -> feedbackService.publishAutomatic(request.inferenceId()))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException.class);
        assertThat(feedbackService.publishedForAttempt(request.selection().attemptId())).isEmpty();
        assertThat(inferences.findById(request.inferenceId()).orElseThrow().getCorrectionFinalizedAt()).isNull();
        assertThat(safety.calls).isZero();
        org.mockito.Mockito.verifyNoInteractions(motor);
    }

    @Test
    void failedMotorHandoffRollsBackInitialFeedbackAuditAndRetentionAndCanRetryWithSameIdentity() {
        var request = completedFeedbackRequest();
        // The handoff is the synchronous event listener, which announces with the pinned rubric
        // breakdown; failing that real call must roll back every row written by the publication.
        org.mockito.Mockito.doThrow(new IllegalStateException("Durable delivery unavailable"))
                .when(motor).publish(org.mockito.ArgumentMatchers.eq(request.selection().attemptId()),
                        org.mockito.ArgumentMatchers.eq(ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus.COMPLETED),
                        org.mockito.ArgumentMatchers.eq(new BigDecimal("62.00")),
                        org.mockito.ArgumentMatchers.isNull(), org.mockito.ArgumentMatchers.any());

        assertThatThrownBy(() -> feedbackService.publishAutomatic(request.inferenceId()))
                .isInstanceOf(IllegalStateException.class).hasMessage("Durable delivery unavailable");
        assertThat(feedbackService.publishedForAttempt(request.selection().attemptId())).isEmpty();
        assertThat(feedbackRepository.count()).isZero();
        assertThat(inferences.findById(request.inferenceId()).orElseThrow().getCorrectionFinalizedAt()).isNull();
        Long revisions = new TransactionTemplate(manager).execute(transaction ->
                (Long) em.createQuery("select count(r) from LlmGradingFeedbackRevisionEntity r").getSingleResult());
        assertThat(revisions).isZero();
        assertThat(store.find(request.inferenceId()).state()).isEqualTo(GradingInferenceState.COMPLETED);

        org.mockito.Mockito.reset(motor);
        var retried = feedbackService.publishAutomatic(request.inferenceId());
        assertThat(retried.feedbackId()).isEqualTo(request.inferenceId());
        assertThat(retried.revision()).isEqualTo(1);
        assertMotorBreakdown(request.selection().attemptId(), retried.grade());
    }

    @Test
    void teacherTakingAuthorityDuringSafetyReviewPreventsLateAutomaticPublication() {
        var request = completedFeedbackRequest();
        safety.afterAssessment = () -> new TransactionTemplate(manager).executeWithoutResult(transaction -> em.persist(
                ar.edu.utn.frc.tup.p4.entities.TeacherCorrectionEntity.builder()
                        .attempt(em.find(AttemptEntity.class, request.selection().attemptId())).version(1)
                        .creationDatetime(Instant.now()).userId("teacher").manualScore(80.0).build()));

        assertThatThrownBy(() -> feedbackService.publishAutomatic(request.inferenceId()))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException.class);
        assertThat(feedbackService.publishedForAttempt(request.selection().attemptId())).isEmpty();
        assertThat(inferences.findById(request.inferenceId()).orElseThrow().getCorrectionFinalizedAt()).isNull();
        org.mockito.Mockito.verifyNoInteractions(motor);
    }

    @Test
    void teacherDraftPreservesUnchangedFeedbackAndOnlyExplicitPublicationChangesTheSameVisibleItem() {
        var request = completedFeedbackRequest();
        var original = feedbackService.publishAutomatic(request.inferenceId());
        var draft = feedbackService.openDraft(request.selection().attemptId(), "teacher");
        assertThat(draft.content()).isEqualTo(original.content());
        var commentId = draft.content().comments().getFirst().commentId();
        feedbackService.editDraft(request.selection().attemptId(), "teacher", new LlmGradingFeedbackService.Edits(
                null, Map.of(), Map.of(commentId, "Teacher explanation"), Set.of()));
        assertThat(feedbackService.publishedForAttempt(request.selection().attemptId()).orElseThrow()).isEqualTo(original);
        assertThat(feedbackService.ownDraft(request.selection().attemptId(), "another-teacher")).isEmpty();
        var published = feedbackService.publishDraft(request.selection().attemptId(), "teacher");
        assertThat(published.feedbackId()).isEqualTo(original.feedbackId());
        assertThat(published.grade()).isEqualByComparingTo(original.grade());
        assertThat(published.content().summary()).isEqualTo(original.content().summary());
        assertThat(published.content().criteria()).isEqualTo(original.content().criteria());
        assertThat(published.content().comments().getFirst().commentId()).isEqualTo(commentId);
        assertThat(published.content().comments().getFirst().content().body()).isEqualTo("Teacher explanation");
        assertThat(published.revision()).isEqualTo(2);
        assertThat(published.teacherModified()).isTrue();
        assertThat(feedbackService.publishAutomatic(request.inferenceId())).isEqualTo(published);
        assertThat(feedbackService.ownDraft(request.selection().attemptId(), "teacher")).isEmpty();
    }

    @Test
    void staleTeacherDraftCannotOverwriteAnotherTeachersPublishedChanges() {
        var request = completedFeedbackRequest();
        feedbackService.publishAutomatic(request.inferenceId());
        feedbackService.openDraft(request.selection().attemptId(), "teacher-a");
        feedbackService.openDraft(request.selection().attemptId(), "teacher-b");
        feedbackService.editDraft(request.selection().attemptId(), "teacher-a",
                new LlmGradingFeedbackService.Edits("New summary", null, null, null));
        feedbackService.publishDraft(request.selection().attemptId(), "teacher-a");
        assertThatThrownBy(() -> feedbackService.publishDraft(request.selection().attemptId(), "teacher-b"))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException.class);
        assertThat(inferences.findById(request.inferenceId()).orElseThrow().isFeedbackDraftOpen()).isTrue();
        feedbackService.discardDraft(request.selection().attemptId(), "teacher-b");
        assertThat(inferences.findById(request.inferenceId()).orElseThrow().isFeedbackDraftOpen()).isFalse();
        assertThat(feedbackService.publishedForAttempt(request.selection().attemptId()).orElseThrow().content().summary())
                .isEqualTo("New summary");
    }

    @Test
    void feedbackDraftsProtectExpiredPayloadWithoutClearingUnrelatedReviewHolds() {
        var request = completedFeedbackRequest();
        feedbackService.publishAutomatic(request.inferenceId());
        boundary(request, Instant.parse("2026-09-01T00:00:00Z"), true);
        feedbackService.openDraft(request.selection().attemptId(), "teacher");
        assertThat(retention.eraseExpiredBatch()).isZero();
        feedbackService.discardDraft(request.selection().attemptId(), "teacher");
        assertThat(inferences.findById(request.inferenceId()).orElseThrow().isRetentionHold()).isTrue();
        assertThat(retention.eraseExpiredBatch()).isZero();
        boundary(request, Instant.parse("2026-09-01T00:00:00Z"), false);
        feedbackService.openDraft(request.selection().attemptId(), "teacher");
        assertThat(retention.eraseExpiredBatch()).isZero();
        feedbackService.discardDraft(request.selection().attemptId(), "teacher");
        assertThat(retention.eraseExpiredBatch()).isEqualTo(1);
        assertThat(feedbackService.publishedForAttempt(request.selection().attemptId())).isPresent();
        feedbackService.openDraft(request.selection().attemptId(), "teacher");
        feedbackService.editDraft(request.selection().attemptId(), "teacher",
                new LlmGradingFeedbackService.Edits("Late teacher clarification", null, null, null));
        assertThat(feedbackService.publishDraft(request.selection().attemptId(), "teacher").content().summary())
                .isEqualTo("Late teacher clarification");
        assertThat(inferences.findById(request.inferenceId()).orElseThrow().getInputSnapshot()).isNull();
    }

    @Test
    void failedSemanticReviewNeverPublishesOrStartsRetention() {
        var request = completedFeedbackRequest();
        safety.approve = false;
        assertThatThrownBy(() -> feedbackService.publishAutomatic(request.inferenceId()))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException.class);
        assertThat(feedbackService.publishedForAttempt(request.selection().attemptId())).isEmpty();
        assertThat(inferences.findById(request.inferenceId()).orElseThrow().getCorrectionFinalizedAt()).isNull();
        safety.fail = true;
        assertThatThrownBy(() -> feedbackService.publishAutomatic(request.inferenceId()))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException.class);
        assertThat(feedbackService.publishedForAttempt(request.selection().attemptId())).isEmpty();
    }

    @Test
    void draftPublicationRollbackRestoresVisibleContentDraftAndRetentionState() {
        var request = completedFeedbackRequest();
        var original = feedbackService.publishAutomatic(request.inferenceId());
        feedbackService.openDraft(request.selection().attemptId(), "teacher");
        feedbackService.editDraft(request.selection().attemptId(), "teacher",
                new LlmGradingFeedbackService.Edits("Uncommitted summary", null, null, null));
        new TransactionTemplate(manager).executeWithoutResult(transaction -> {
            feedbackService.publishDraft(request.selection().attemptId(), "teacher");
            transaction.setRollbackOnly();
        });
        assertThat(feedbackService.publishedForAttempt(request.selection().attemptId()).orElseThrow()).isEqualTo(original);
        assertThat(feedbackService.ownDraft(request.selection().attemptId(), "teacher")).isPresent();
        assertThat(inferences.findById(request.inferenceId()).orElseThrow().isFeedbackDraftOpen()).isTrue();
    }

    @Test
    void aTeacherGradeBeforeDispatchPreventsNewSpending() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        new TransactionTemplate(manager).executeWithoutResult(transaction -> em.persist(
                ar.edu.utn.frc.tup.p4.entities.TeacherCorrectionEntity.builder()
                        .attempt(em.find(AttemptEntity.class, request.selection().attemptId())).version(1)
                        .creationDatetime(Instant.now()).userId("teacher").manualScore(80.0).build()));
        assertThat(store.claim(request.inferenceId())).isEmpty();
        assertThat(store.find(request.inferenceId()).state()).isEqualTo(GradingInferenceState.CANCELLED);
    }

    @Test
    void anExistingTeacherGradePreventsInitialAutomaticPublication() {
        var request = completedFeedbackRequest();
        new TransactionTemplate(manager).executeWithoutResult(transaction -> em.persist(
                ar.edu.utn.frc.tup.p4.entities.TeacherCorrectionEntity.builder()
                        .attempt(em.find(AttemptEntity.class, request.selection().attemptId())).version(1)
                        .creationDatetime(Instant.now()).userId("teacher").manualScore(80.0).build()));
        assertThatThrownBy(() -> feedbackService.publishAutomatic(request.inferenceId()))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException.class);
        assertThat(feedbackService.publishedForAttempt(request.selection().attemptId())).isEmpty();
    }

    @Test
    void aLaterManualGradeAlwaysWinsWhileAutomaticReplayCannotReplaceTeacherAuthority() {
        var request = completedFeedbackRequest();
        var automatic = feedbackService.publishAutomatic(request.inferenceId());
        new TransactionTemplate(manager).executeWithoutResult(transaction -> em.persist(
                ar.edu.utn.frc.tup.p4.entities.TeacherCorrectionEntity.builder()
                        .attempt(em.find(AttemptEntity.class, request.selection().attemptId())).version(1)
                        .creationDatetime(Instant.now()).userId("teacher").manualScore(85.0).build()));
        var visible = feedbackService.publishedForAttempt(request.selection().attemptId()).orElseThrow();
        assertThat(visible.grade()).isEqualByComparingTo("85.00");
        assertThat(visible.teacherModified()).isTrue();
        assertThat(visible.feedbackId()).isEqualTo(automatic.feedbackId());
        assertThat(feedbackService.publishAutomatic(request.inferenceId()).grade()).isEqualByComparingTo("85.00");
        assertThat(feedbackRepository.findById(request.inferenceId()).orElseThrow().getGrade()).isEqualByComparingTo("62.00");
    }

    @Test
    void rejectedSemanticCommentDoesNotBlockTheIndependentlyApprovedGradeAndGeneralFeedback() {
        var request = completedFeedbackRequest();
        safety.approveComments = false;
        var visible = feedbackService.publishAutomatic(request.inferenceId());
        assertThat(visible.grade()).isEqualByComparingTo("62.00");
        assertThat(visible.content().comments()).isEmpty();
        assertThat(visible.content().summary()).isEqualTo("Summary.");
    }

    @Test
    void cancellationDuringSafetyReviewPreventsPublicationAndRetentionFinality() {
        var request = completedFeedbackRequest();
        safety.afterAssessment = () -> store.cancel(request.inferenceId());
        assertThatThrownBy(() -> feedbackService.publishAutomatic(request.inferenceId()))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException.class);
        assertThat(feedbackService.publishedForAttempt(request.selection().attemptId())).isEmpty();
        assertThat(inferences.findById(request.inferenceId()).orElseThrow().getCorrectionFinalizedAt()).isNull();
    }

    @Test
    void concurrentInitialPublicationsReturnOneStableFeedbackAndOneAuditRevision() throws Exception {
        var request = completedFeedbackRequest();
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> { start.await(); return feedbackService.publishAutomatic(request.inferenceId()); });
            var second = workers.submit(() -> { start.await(); return feedbackService.publishAutomatic(request.inferenceId()); });
            start.countDown();
            assertThat(first.get(15, TimeUnit.SECONDS)).isEqualTo(second.get(15, TimeUnit.SECONDS));
        }
        assertThat(feedbackRepository.count()).isEqualTo(1);
        Long revisions = new TransactionTemplate(manager).execute(transaction ->
                (Long) em.createQuery("select count(r) from LlmGradingFeedbackRevisionEntity r").getSingleResult());
        assertThat(revisions).isEqualTo(1L);
    }

    @Test
    void teacherCanAddNewGuidanceWithoutLosingOriginalObservationsOrChangingTheFeedbackIdentity() {
        var request = completedFeedbackRequest();
        var original = feedbackService.publishAutomatic(request.inferenceId());
        feedbackService.openDraft(request.selection().attemptId(), "teacher");
        var added = new ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService.PreparedFeedbackComment(
                SHA, new GradingCodeComment("code_quality", "Main.java", 1, 1, "Additional teacher observation"));
        var working = feedbackService.addDraftComment(request.selection().attemptId(), "teacher", added);
        assertThat(working.content().comments()).hasSize(2);
        assertThat(feedbackService.publishedForAttempt(request.selection().attemptId()).orElseThrow()).isEqualTo(original);
        var published = feedbackService.publishDraft(request.selection().attemptId(), "teacher");
        assertThat(published.feedbackId()).isEqualTo(original.feedbackId());
        assertThat(published.content().comments()).hasSize(2).contains(original.content().comments().getFirst());
        feedbackService.openDraft(request.selection().attemptId(), "teacher");
        var wrongCommit = new ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService.PreparedFeedbackComment(
                "b".repeat(40), added.content());
        assertThatThrownBy(() -> feedbackService.addDraftComment(request.selection().attemptId(), "teacher", wrongCommit))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException.class);
    }

    @Test
    void correctionQueriesReadCommittedPublicationNotPrivateDraftsAndSurvivePayloadErasure() {
        var request = completedFeedbackRequest();
        var published = feedbackService.publishAutomatic(request.inferenceId());
        var queries = new CorrectionQueryService(attempts,
                org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository.class),
                org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository.class),
                new EngineCorrectionMapper(), org.mockito.Mockito.mock(CorrectionRubricMapper.class),
                new AttemptReadAccessPolicy(org.mockito.Mockito.mock(
                        ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy.class)),
                org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.workspace.application.SubmissionReadPolicy.class), feedbackService,
                org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.class),
                new ChallengeAccessPolicy(new RequestTeachingMemberships(org.mockito.Mockito.mock(TeachingMembershipPort.class))),
                new ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry());
        var transactions = new TransactionTemplate(manager);
        feedbackService.openDraft(request.selection().attemptId(), "teacher");
        feedbackService.editDraft(request.selection().attemptId(), "teacher",
                new LlmGradingFeedbackService.Edits("PRIVATE_DRAFT_NOT_PUBLISHED", null, null, null));

        var before = transactions.execute(transaction -> queries.findLatest(request.selection().attemptId(), "student", true, false));
        assertThat(before.getGradingFeedback().content().summary()).isEqualTo(published.content().summary());
        assertThat(before.getGradingFeedback().grade()).isEqualByComparingTo("62.00");
        assertThat(before.getQuality()).isNull();
        feedbackService.discardDraft(request.selection().attemptId(), "teacher");
        boundary(request, Instant.parse("2026-09-01T00:00:00Z"), false);
        assertThat(retention.eraseExpiredBatch()).isEqualTo(1);

        var summary = transactions.execute(transaction -> queries.summary(request.selection().attemptId(), "student", true, false, "en"));
        assertThat(summary.gradingFeedback().grade()).isEqualByComparingTo("62.00");
        assertThat(summary.gradingFeedback().commentCount()).isEqualTo(1);
        feedbackService.openDraft(request.selection().attemptId(), "teacher");
        feedbackService.editDraft(request.selection().attemptId(), "teacher",
                new LlmGradingFeedbackService.Edits("Published clarification after erasure", null, null, null));
        feedbackService.publishDraft(request.selection().attemptId(), "teacher");

        var after = transactions.execute(transaction -> queries.findById(request.selection().attemptId(), request.inferenceId(),
                "student", true, false));
        assertThat(after.getCorrectionId()).isEqualTo(before.getCorrectionId());
        assertThat(after.getGradingFeedback().revision()).isEqualTo(2);
        assertThat(after.getGradingFeedback().content().summary()).isEqualTo("Published clarification after erasure");
        String json = tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(after);
        assertThat(json).doesNotContain("PRIVATE_GUIDANCE", "PRIVATE_DRAFT_NOT_PUBLISHED", "payload_hash", "input_snapshot");
        assertThat(inferences.findById(request.inferenceId()).orElseThrow().getInputSnapshot()).isNull();
        assertThat(safety.calls).isEqualTo(1);
    }

    @Test
    void recoveryActionsAreClaimedOnceAndTeacherIsNotifiedAtMostOnce() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        Instant due = Instant.parse("2026-10-22T00:00:00Z");

        recoveryService.schedule(request.inferenceId(), GradingRecoveryAction.RECONCILE, due);

        var first = recoveryService.claimDue(due.plusSeconds(1), 10);
        assertThat(first).extracting(LlmGradingRecoveryService.Claim::inferenceId).contains(request.inferenceId());
        assertThat(recoveryService.claimDue(due.plusSeconds(1), 10)).isEmpty();
        assertThatThrownBy(() -> recoveryService.complete(new LlmGradingRecoveryService.Claim(
                request.inferenceId(), UUID.randomUUID()), GradingRecoveryAction.NONE, due))
                .isInstanceOf(IllegalStateException.class);
        recoveryService.complete(first.getFirst(), GradingRecoveryAction.NONE, due);
        assertThat(recoveryService.claimDue(due.plusSeconds(2), 10)).isEmpty();

        assertThat(recoveryService.notifyTeacherOnce(request.inferenceId(), due)).isTrue();
        assertThat(recoveryService.notifyTeacherOnce(request.inferenceId(), due.plusSeconds(30))).isFalse();
    }

    @Test
    void teacherNoticeIsDeliveredOnceAndRetriedAfterAChannelFailure() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        Instant due = Instant.parse("2026-10-22T00:00:00Z");
        var sends = new java.util.concurrent.atomic.AtomicInteger();

        assertThatThrownBy(() -> recoveryService.deliverTeacherNoticeOnce(request.inferenceId(), due,
                id -> { throw new IllegalStateException("channel down"); }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(inferences.findById(request.inferenceId()).orElseThrow().getTeacherNotifiedAt()).isNull();
        assertThat(recoveryService.deliverTeacherNoticeOnce(request.inferenceId(), due.plusSeconds(1),
                id -> sends.incrementAndGet())).isTrue();
        assertThat(recoveryService.deliverTeacherNoticeOnce(request.inferenceId(), due.plusSeconds(2),
                id -> sends.incrementAndGet())).isFalse();
        assertThat(sends).hasValue(1);
    }

    @Test
    void aTeacherCorrectionCancelsScheduledAutomaticWork() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        Instant due = Instant.parse("2026-10-22T00:00:00Z");
        recoveryService.schedule(request.inferenceId(), GradingRecoveryAction.RETRY_DISPATCH, due);

        assertThat(recoveryService.cancelForTeacher(request.selection().attemptId())).isTrue();
        assertThat(recoveryService.claimDue(due.plusSeconds(60), 10)).isEmpty();
        assertThat(recoveryService.cancelForTeacher(request.selection().attemptId())).isFalse();
    }

    @Test
    void anExpiredClaimBecomesAvailableToAnotherWorkerWithoutDuplicatingIt() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        Instant due = Instant.parse("2026-10-22T00:00:00Z");
        recoveryService.schedule(request.inferenceId(), GradingRecoveryAction.RECONCILE, due);

        assertThat(recoveryService.claimDue(due.plusSeconds(1), 10)).hasSize(1);
        assertThat(recoveryService.claimDue(due.plusSeconds(2), 10)).isEmpty();
        assertThat(recoveryService.claimDue(due.plus(java.time.Duration.ofMinutes(16)), 10)).hasSize(1);
    }

    @Test
    void completingWithAShortWaitReleasesTheClaimSoThePollIsNotHeldBackByTheClaimWindow() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        Instant t0 = Instant.parse("2026-10-22T00:00:00Z");
        recoveryService.schedule(request.inferenceId(), GradingRecoveryAction.RECONCILE, t0);

        var first = recoveryService.claimDue(t0.plusSeconds(1), 10).getFirst();
        recoveryService.complete(first, GradingRecoveryAction.RECONCILE, t0.plusSeconds(16));

        assertThat(recoveryService.claimDue(t0.plusSeconds(10), 10)).isEmpty();
        var second = recoveryService.claimDue(t0.plusSeconds(17), 10);
        assertThat(second).hasSize(1);
        // the released claim has no authority any more, and neither has a foreign token
        assertThatThrownBy(() -> recoveryService.complete(first, GradingRecoveryAction.NONE, t0))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> recoveryService.complete(new LlmGradingRecoveryService.Claim(
                request.inferenceId(), UUID.randomUUID()), GradingRecoveryAction.NONE, t0))
                .isInstanceOf(IllegalStateException.class);
        // the new owner stays fenced against a third worker, and a crashed owner still loses it after 15 minutes
        assertThat(recoveryService.claimDue(t0.plusSeconds(18), 10)).isEmpty();
        assertThat(recoveryService.claimDue(t0.plusSeconds(17).plus(java.time.Duration.ofMinutes(14)), 10)).isEmpty();
        assertThat(recoveryService.claimDue(t0.plusSeconds(17).plus(java.time.Duration.ofMinutes(16)), 10)).hasSize(1);
    }

    @Test
    @SuppressWarnings("unchecked")
    void anAcceptedDispatchIsPolledSoonThroughTheRealScheduleAndNeverPostedAgain() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        var peer = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport.class);
        org.springframework.beans.factory.ObjectProvider<ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport> provider =
                org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class);
        org.mockito.Mockito.when(provider.getIfAvailable()).thenReturn(peer);
        var accepted = new ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport.Response(202, "{}", null);
        org.mockito.Mockito.when(peer.post(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any())).thenReturn(accepted);
        org.mockito.Mockito.when(peer.get(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenReturn(accepted);
        // the reservation was stored at 2026-10-21T00:00:00Z, so the row is 5 s old
        var now = Instant.parse("2026-10-21T00:00:05Z");
        var handler = new DefaultGradingRecoveryHandler(store, recoveryService, provider,
                new ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingWireResponseReader(),
                new ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryProperties(
                        java.time.Duration.ofHours(6), java.time.Duration.ofHours(6), java.time.Duration.ofHours(24),
                        java.time.Duration.ofSeconds(15), java.time.Duration.ofSeconds(60),
                        java.time.Duration.ofMinutes(10)),
                Clock.fixed(now, ZoneOffset.UTC), feedbackService, org.mockito.Mockito.mock(GradingPlanLlmAcceptanceService.class),
                org.mockito.Mockito.mock(GradingInferenceRetryService.class),
                new ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceLimitsProperties(240000, 8192));
        recoveryService.schedule(request.inferenceId(), GradingRecoveryAction.RETRY_DISPATCH, now);

        handler.handle(recoveryService.claimDue(now, 10).getFirst());

        assertThat(store.find(request.inferenceId()).state()).isEqualTo(GradingInferenceState.UNKNOWN);
        assertThat(recoveryService.claimDue(now.plusSeconds(10), 10)).isEmpty();
        var poll = recoveryService.claimDue(now.plusSeconds(16), 10);
        assertThat(poll).hasSize(1);

        handler.handle(poll.getFirst());

        // a second pass only looked the operation up: one POST in total, and the poll is due again
        org.mockito.Mockito.verify(peer, org.mockito.Mockito.times(1)).post(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        org.mockito.Mockito.verify(peer, org.mockito.Mockito.times(1)).get(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq(request.inferenceId()));
        assertThat(recoveryService.claimDue(now.plusSeconds(16), 10)).hasSize(1);
    }

    @Test
    void outcomesScheduleTheirDurableNextActionInsteadOfAnInMemoryRetry() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        var claim = store.claim(request.inferenceId()).orElseThrow();

        store.record(request.inferenceId(), claim.token(), new GradingInferencePort.NotDispatched());

        var row = inferences.findById(request.inferenceId()).orElseThrow();
        assertThat(row.getRecoveryAction()).isEqualTo(GradingRecoveryAction.RETRY_DISPATCH);
        assertThat(row.getRecoveryActionAt()).isEqualTo(Instant.parse("2026-10-21T06:00:00Z"));
        assertThat(recoveryService.claimDue(Instant.parse("2026-10-21T05:59:00Z"), 10)).isEmpty();
        assertThat(recoveryService.claimDue(Instant.parse("2026-10-21T06:01:00Z"), 10)).hasSize(1);
    }

    @Test
    void theRepairNoteOfASchemaFailureIsNeverCarriedPastTheNextOutcome() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        var id = request.inferenceId();
        var first = store.claim(id).orElseThrow();
        store.record(id, first.token(), new GradingInferencePort.Failed("SCHEMA_INVALID",
                List.of("/summary: violates minLength 10")));
        assertThat(store.find(id).repairNote()).isEqualTo("/summary: violates minLength 10");

        resetForRetry(id);
        var second = store.claim(id).orElseThrow();
        assertThat(store.find(id).repairNote()).isEqualTo("/summary: violates minLength 10");
        store.record(id, second.token(), new GradingInferencePort.Failed("PROVIDER_ERROR"));

        assertThat(store.find(id).repairNote()).isNull();
    }

    @Test
    void aCompletedAnswerOurValidatorRejectsAlsoClearsTheNoteOfThePreviousAttempt() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        var id = request.inferenceId();
        var first = store.claim(id).orElseThrow();
        store.record(id, first.token(), new GradingInferencePort.Failed("SCHEMA_INVALID",
                List.of("/summary: violates minLength 10")));
        resetForRetry(id);
        var second = store.claim(id).orElseThrow();
        assertThat(store.find(id).repairNote()).isNotNull();

        var rejected = store.record(id, second.token(), completed(request, "101"));

        assertThat(rejected.outcomeCode()).isEqualTo("INVALID_RESPONSE");
        assertThat(rejected.repairNote()).isNull();
    }

    private void resetForRetry(UUID id) {
        new TransactionTemplate(manager).executeWithoutResult(transaction -> {
            var row = inferences.findById(id).orElseThrow();
            row.resetForRetry(Instant.parse("2026-10-21T05:00:00Z"), Instant.parse("2026-10-21T05:00:30Z"));
            inferences.saveAndFlush(row);
        });
    }

    @Test
    void aCompletedOutcomeStaysRecoverableForPublicationButCannotBeDispatchedAgain() {
        var request = completedFeedbackRequest();

        assertThat(inferences.findById(request.inferenceId()).orElseThrow().getRecoveryAction())
                .isEqualTo(GradingRecoveryAction.RETRY_DISPATCH);
        assertThat(store.claim(request.inferenceId())).isEmpty();
    }

    private void recordWithFallback(String reason) {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE);
        store.reserve(request);
        var claim = store.claim(request.inferenceId()).orElseThrow();
        var output = completed(request, "90");
        store.record(request.inferenceId(), claim.token(), new GradingInferencePort.Completed(output.inferenceId(),
                output.payloadHash(), output.scores(), output.summary(), List.of(), 0, null,
                new GradingInferencePort.Credential("ORGANIZATION", reason, "deepseek-v4.1-flash")));
    }

    @Test
    void aRealFallbackIsCountedOnce() {
        recordWithFallback("TEACHER_KEY_REJECTED");

        org.mockito.Mockito.verify(metrics, org.mockito.Mockito.times(1)).teacherKeyFallback("TEACHER_KEY_REJECTED");
        org.mockito.Mockito.verifyNoMoreInteractions(metrics);
    }

    @Test
    void noTeacherKeyIsNotCountedAsAFallback() {
        recordWithFallback("NO_TEACHER_KEY");

        org.mockito.Mockito.verify(metrics, org.mockito.Mockito.never()).teacherKeyFallback(
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void aTeacherEditKeepsTheNewFields() {
        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE, true);
        store.reserve(request);
        var claim = store.claim(request.inferenceId()).orElseThrow();
        var output = completed(request, "90");
        var scores = List.of(new CriterionScore("functional_correctness", BigDecimal.valueOf(50), "Feedback.", null,
                List.of("Covers the main cases."), List.of("Check the empty input.")), output.scores().get(1));
        store.record(request.inferenceId(), claim.token(), new GradingInferencePort.Completed(output.inferenceId(),
                output.payloadHash(), scores, "Summary.", List.of(), 0, "The last file looks truncated."));
        String attemptId = request.selection().attemptId();

        var automatic = feedbackService.publishAutomatic(request.inferenceId());

        assertThat(automatic.content().criteria().get(0).strengths()).containsExactly("Covers the main cases.");
        assertThat(feedbackService.aiNotesForAttempt(attemptId)).contains("The last file looks truncated.");
        feedbackService.openDraft(attemptId, "teacher");
        feedbackService.editDraft(attemptId, "teacher", new LlmGradingFeedbackService.Edits("Teacher summary",
                java.util.Map.of("functional_correctness", "Edited feedback."), null, null));
        var edited = feedbackService.publishDraft(attemptId, "teacher").content().criteria().get(0);
        assertThat(edited.feedback()).isEqualTo("Edited feedback.");
        assertThat(edited.strengths()).containsExactly("Covers the main cases.");
        assertThat(edited.improvements()).containsExactly("Check the empty input.");
        assertThat(feedbackService.aiNotesForAttempt(attemptId)).contains("The last file looks truncated.");
    }

    private GradingInferenceRequest completedFeedbackRequest() {        var request = fixture(ExecutionType.SUBMIT, ExecutionStatus.DONE, true);
        store.reserve(request);
        var claim = store.claim(request.inferenceId()).orElseThrow();
        var output = completed(request, "90");
        store.record(request.inferenceId(), claim.token(), new GradingInferencePort.Completed(output.inferenceId(), output.payloadHash(),
                output.scores(), output.summary(), List.of(new GradingCodeComment("code_quality", "Main.java", 1, 1,
                        "Review the responsibilities of this class.")), 0));
        return request;
    }

    private GradingInferenceRequest fixture(ExecutionType executionType, ExecutionStatus executionStatus) {
        return fixture(executionType, executionStatus, false);
    }

    private GradingInferenceRequest fixture(ExecutionType executionType, ExecutionStatus executionStatus, boolean comments) {
        var challenge = new TransactionTemplate(manager).execute(transaction -> {
            var type = em.find(ChallengeTypeEntity.class, "java-algorithms-auto-tests-v1");
            if (type == null) {
                var language = LanguageEntity.builder().id(id()).name("JAVA").build();
                em.persist(language);
                var profile = ProfileEntity.builder().id(id()).name("technical").language(language).version(1).active(true).build();
                em.persist(profile);
                type = ChallengeTypeEntity.builder().id("java-algorithms-auto-tests-v1").profile(profile).active(true).version(1)
                        .modificationDatetime(Instant.now()).build();
                em.persist(type);
            }
            return challenges.saveAndFlush(PracticalChallengeEntity.builder().id(id()).challengeType(type).statement("statement")
                    .userCreatorId("teacher").repositoryUrl("local://template").creationDatetime(Instant.now()).version(1).build());
        });
        var defaults = DefaultGradingRubric.create();
        var rubric = versions.select(challenge.getId(), "teacher", new GradingRubric(defaults.criteria(), List.of(
                new GradingRubric.InstructionSection("private", "Private", "PRIVATE_GUIDANCE"))));
        if (comments) {
            var content = rubric.rubric();
            rubric = new TransactionTemplate(manager).execute(transaction -> {
                var stored = ar.edu.utn.frc.tup.p4.entities.LlmGradingVersionEntity.builder().id(UUID.randomUUID())
                        .practicalChallengeId(challenge.getId()).version(2).promptTemplateVersion("practical-grading-v2")
                        .rubricContent(tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(content))
                        .createdAt(Instant.now()).build();
                em.persist(stored);
                em.find(PracticalChallengeEntity.class, challenge.getId()).selectLlmGradingVersion(stored);
                return versions.find(stored.getId());
            });
        }
        var pendingAttempt = AttemptEntity.builder().id(id()).practicalChallenge(challenge).creationDatetime(Instant.now())
                .courseCohortId("cohort").studentId("student").submittedSha(SHA).submissionDatetime(Instant.now()).build();
        AttemptEntity attempt;
        if (comments) {
            // Historical pinned v2 attempts must remain recoverable without retroactive approval.
            pendingAttempt.pinLlmGradingVersion(rubric.versionId());
            pendingAttempt.pinGradingEvaluator(ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.LLM);
            attempt = attempts.saveAndFlush(pendingAttempt);
        } else {
            var preview = versions.prompt(challenge.getId(), "teacher").orElseThrow();
            versions.approvePrompt(challenge.getId(), "teacher", new ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest(
                    preview.rubricVersionId(), preview.previewSha256()));
            versions.selectEvaluator(challenge.getId(), "teacher", ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.LLM);
            attempt = versions.persistNewAttempt(pendingAttempt);
        }
        var execution = executions.saveAndFlush(ExecutionEntity.builder().attempt(attempt).sandboxExecutionId(id())
                .creationDatetime(Instant.now()).type(executionType).status(executionStatus).build());
        var selection = new RepositoryGradingSelection(attempt.getId(), challenge.getId(), RepositoryGradingSelection.Mode.LLM, rubric);
        var submission = new GradingInferenceRequest.Submission(attempt.getId(), challenge.getId(), "cohort", SHA, ProgrammingLanguage.JAVA,
                "statement", List.of(SourceFile.builder().path("Main.java").content("source").build()));
        return new GradingInferenceRequest(UUID.randomUUID(), selection, submission,
                new GradingInferenceRequest.ExecutionEvidence(execution.getSandboxExecutionId(), 2, 2, 1, 0));
    }

    private static ExecutionEntity duplicateExecution(AttemptEntity attempt, String run, ExecutionStatus status,
            Instant created) {
        return ExecutionEntity.builder().attempt(attempt).sandboxExecutionId(run).creationDatetime(created)
                .type(ExecutionType.SUBMIT).status(status).build();
    }

    private static GradingInferencePort.Completed completed(GradingInferenceRequest request, String qualityScore) {
        return new GradingInferencePort.Completed(request.inferenceId(), request.payloadHash(), List.of(
                new CriterionScore("functional_correctness", BigDecimal.valueOf(50), "Feedback."),
                new CriterionScore("code_quality", new BigDecimal(qualityScore), "Feedback.")), "Summary.");
    }

    private static String id() {
        return UUID.randomUUID().toString();
    }

    @TestConfiguration
    static class TimeConfiguration {
        @Bean
        TestSafety safety() {
            return new TestSafety();
        }
        @Bean
        GradingRetentionProperties retentionProperties() {
            return new GradingRetentionProperties(30, 1);
        }

        @Bean
        ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryProperties recoveryProperties() {
            return new ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryProperties(
                    java.time.Duration.ofHours(6), java.time.Duration.ofHours(6), java.time.Duration.ofHours(24),
                    java.time.Duration.ofSeconds(15), java.time.Duration.ofSeconds(60),
                    java.time.Duration.ofMinutes(10));
        }

        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-10-21T00:00:00Z"), ZoneOffset.UTC);
        }
    }

    static class TestSafety implements GradingPublicationSafetyPort {
        boolean approve = true;
        boolean fail;
        int calls;
        boolean approveComments = true;
        Runnable afterAssessment;

        @Override
        public Assessment assess(GradingInferenceRequest input, GradingInferencePort.Completed output) {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            calls++;
            if (fail) {
                throw new IllegalStateException("Synthetic safety review failure");
            }
            if (afterAssessment != null) {
                afterAssessment.run();
            }
            return new Assessment(approve, approveComments ? java.util.stream.IntStream.range(0, output.comments().size()).boxed()
                    .collect(java.util.stream.Collectors.toSet()) : Set.of());
        }
    }
}
