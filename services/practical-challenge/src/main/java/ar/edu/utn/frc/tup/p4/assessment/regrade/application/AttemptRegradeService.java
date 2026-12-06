package ar.edu.utn.frc.tup.p4.assessment.regrade.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.AttemptRegrade;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeOutcome;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeConflictException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeValidationException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure.AttemptRegradeRepository;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeComment;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeReview;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.FieldIssue;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.AttemptCodeReviewRepository;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixEvaluationReferences;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringEvaluationReferences;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Teacher re-correction of a submitted attempt: applies the suggestions of one published review to a
 * copy of the frozen submission and runs the copy to show the grade it would get.
 *
 * <p>The attempt is never changed. The copy is run through the {@link RegradeRunner} port: in phase 1
 * that is the local, synchronous runner; without a runner the request is refused with 503. The
 * re-correction is stored in {@code attempt_regrades} only, so {@code engine_corrections}, the grade
 * and the Motor stay as they were.
 */
@Service
@Slf4j
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class AttemptRegradeService {

    /** Field that names the review in the errors of the request. */
    private static final String CODE_REVIEW_ID = "code_review_id";

    /** Persistence of the re-corrections. */
    private final AttemptRegradeRepository regrades;

    /** Persistence of the reviews and their comments, read only. */
    private final AttemptCodeReviewRepository reviews;

    /** Attempts, read only, to compare the submitted SHA. */
    private final AttemptJpaRepository attempts;

    /** Read-only inputs of the copy: files, tests, rubric and base correction. */
    private final RegradeInputs inputs;

    /** The runner of the copies; absent in a deployment without one. */
    private final ObjectProvider<RegradeRunner> runner;

    /** Time source for the instants of the re-correction. */
    private final Clock clock;

    /** Keeps the references a retest run is graded with; null when absent. */
    private RegradeReferenceOverrides overrides;

    /** How long a pending re-correction may wait for its result before it is declared lost. */
    private final Duration pendingWait;

    /**
     * Creates the service.
     * @param regradeRepository persistence of the re-corrections
     * @param reviewRepository persistence of the reviews
     * @param attemptRepository attempts
     * @param regradeInputs read-only inputs of the copy
     * @param regradeRunner the runner of the copies, may be absent
     * @param timeSource time source
     * @param pendingWaitMinutes minutes a pending re-correction may wait for its result
     */
    public AttemptRegradeService(AttemptRegradeRepository regradeRepository,
            AttemptCodeReviewRepository reviewRepository, AttemptJpaRepository attemptRepository,
            RegradeInputs regradeInputs, ObjectProvider<RegradeRunner> regradeRunner, Clock timeSource,
            @Value("${app.regrade.pending-wait-minutes:30}") long pendingWaitMinutes) {
        this.regrades = regradeRepository;
        this.reviews = reviewRepository;
        this.attempts = attemptRepository;
        this.inputs = regradeInputs;
        this.runner = regradeRunner;
        this.clock = timeSource;
        this.pendingWait = Duration.ofMinutes(pendingWaitMinutes);
    }

    /**
     * Wires the store of the references of a retest run, absent when no consumer needs it.
     * @param referenceOverrides the store
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setReferenceOverrides(RegradeReferenceOverrides referenceOverrides) {
        this.overrides = referenceOverrides;
    }

    /**
     * Re-corrects an attempt with the suggestions of one of its published reviews.
     * @param attemptId the attempt
     * @param professorId the assigned professor who asks
     * @param codeReviewId the published review whose suggestions are applied
     * @return the stored re-correction, COMPLETED, NO_COMPILE, ERROR or PENDING
     * @throws EvidenceAttemptNotFoundException if the attempt does not exist
     * @throws RegradeValidationException if the review is not published in this attempt
     * @throws RegradeConflictException if the submission changed, there is nothing to apply, or no pin
     * @throws RegradeUnavailableException if this deployment has no runner or the copy cannot be read
     */
    public AttemptRegrade request(String attemptId, String professorId, UUID codeReviewId) {
        AttemptEntity attempt = attempts.findById(attemptId)
                .orElseThrow(() -> new EvidenceAttemptNotFoundException(attemptId));
        CodeReview review = publishedReview(attemptId, codeReviewId);
        RegradeRunner executor = runner.getIfAvailable();
        if (executor == null) {
            throw new RegradeUnavailableException("Teacher re-correction is not available in this deployment.");
        }
        if (attempt.getSubmittedSha() == null || !attempt.getSubmittedSha().equals(review.submissionSha())) {
            throw new RegradeConflictException("The submission changed after the review was published. "
                    + "Review the current submission again.");
        }
        if (reviews.hasRevisions(review.reviewId())) {
            throw new RegradeConflictException("The review has post-publication edits. "
                    + "Publish a new round to regrade it.");
        }
        List<CodeComment> suggestions = reviews.findComments(review.reviewId()).stream()
                .filter(comment -> comment.suggestion() != null).toList();
        if (suggestions.isEmpty()) {
            throw new RegradeConflictException(SuggestionApplier.NOTHING_TO_REGRADE);
        }
        List<SourceFile> files = inputs.files(attemptId);
        EvaluationProfile profile = inputs.profile(attempt);
        var bugFixReferences = inputs.references(attempt);
        var refactoringReferences = inputs.refactoringReferences(attempt);
        List<FileContent> tests = executor.requiresLocalTestFiles() ? inputs.tests(attempt, profile) : List.of();
        List<SourceFile> copy = SuggestionApplier.apply(files, suggestions);

        AttemptRegrade pending = new AttemptRegrade(UUID.randomUUID(), attemptId, codeReviewId,
                inputs.latestCorrectionId(attemptId), attempt.getSubmittedSha(),
                suggestions.stream().map(CodeComment::commentId).toList(), null, RegradeStatus.PENDING, null,
                null, List.of(), null, professorId, clock.instant(), null);
        regrades.insert(pending);
        RegradeRequest request = new RegradeRequest(pending.regradeId(), attempt, copy, tests, profile,
                bugFixReferences, refactoringReferences);
        regrades.record(pending.regradeId(), run(executor, request), clock.instant());
        return regrades.find(attemptId, pending.regradeId()).orElseThrow();
    }

    /**
     * Runs the frozen submission of an attempt again, with no suggestion applied, against the tests the
     * challenge has now. It is the engine of a retest after a professor changed the tests: the row has no
     * code review and keeps the same lifecycle as any re-correction, so the runners, the pending wait and the
     * sandbox result handler are the ones of {@link #request}. Nothing here changes the attempt, its
     * corrections or its grade.
     * @param attemptId the attempt
     * @param professorId the professor who asked for the retest
     * @return the stored re-correction, COMPLETED, NO_COMPILE, ERROR or PENDING
     * @throws EvidenceAttemptNotFoundException if the attempt does not exist
     * @throws RegradeConflictException if the attempt has no submission, or its challenge pins its own baselines
     * @throws RegradeUnavailableException if this deployment has no runner or the submission cannot be read
     */
    public AttemptRegrade requestRetest(String attemptId, String professorId) {
        return requestRetest(attemptId, professorId, false);
    }

    /**
     * Runs the frozen submission of an attempt again, as {@link #requestRetest(String, String)} does, optionally
     * graded with the rubric the challenge has now instead of the one pinned to the attempt.
     * @param attemptId the attempt
     * @param professorId the professor who asked for the retest
     * @param currentRubric whether to grade with the current rubric of the challenge, an explicit exception to the
     *        rule that a rubric is fixed when an attempt starts
     * @return the stored re-correction, COMPLETED, NO_COMPILE, ERROR or PENDING
     * @throws EvidenceAttemptNotFoundException if the attempt does not exist
     * @throws RegradeConflictException if the attempt has no submission
     * @throws RegradeUnavailableException if this deployment has no runner or the submission cannot be read
     */
    public AttemptRegrade requestRetest(String attemptId, String professorId, boolean currentRubric) {
        return requestRetest(attemptId, professorId, currentRubric, null);
    }

    /**
     * Runs the frozen submission of an attempt again against a fixed tests commit: the one a retest batch pinned
     * when it was asked, so an edit of the challenge while the batch runs never changes what it runs against.
     * @param attemptId the attempt
     * @param professorId the professor who asked for the retest
     * @param currentRubric whether to grade with the current rubric of the challenge
     * @param testsSha the tests commit to run against, or null for the tests the challenge has now
     * @return the stored re-correction, COMPLETED, NO_COMPILE, ERROR or PENDING
     * @throws EvidenceAttemptNotFoundException if the attempt does not exist
     * @throws RegradeConflictException if the attempt has no submission
     * @throws RegradeUnavailableException if this deployment has no runner or the submission cannot be read
     */
    public AttemptRegrade requestRetest(String attemptId, String professorId, boolean currentRubric,
            String testsSha) {
        // The retest queue calls this from a scheduler thread, with no open session: the challenge and its type
        // are read by the same query, so nothing below touches a lazy association of a detached entity.
        AttemptEntity attempt = attempts.findByIdWithEvaluationContext(attemptId)
                .orElseThrow(() -> new EvidenceAttemptNotFoundException(attemptId));
        RegradeRunner executor = runner.getIfAvailable();
        if (executor == null) {
            throw new RegradeUnavailableException("Teacher re-correction is not available in this deployment.");
        }
        if (attempt.getSubmittedSha() == null) {
            throw new RegradeConflictException("The attempt has no submission to run again.");
        }
        BugFixEvaluationReferences references = inputs.references(attempt) == null ? null
                : inputs.retestReferences(attempt, testsSha);
        EvaluationProfile profile = currentRubric ? inputs.currentProfile(attempt) : inputs.profile(attempt);
        RefactoringEvaluationReferences refactoring = inputs.refactoringReferences(attempt) == null ? null
                : inputs.retestRefactoringReferences(attempt, profile.getStyleChecks(), testsSha);
        List<SourceFile> files = inputs.files(attemptId);
        List<FileContent> tests = !executor.requiresLocalTestFiles() ? List.of()
                : retestTests(attempt, profile, references, refactoring, testsSha);

        AttemptRegrade pending = new AttemptRegrade(UUID.randomUUID(), attemptId, null,
                inputs.latestCorrectionId(attemptId), attempt.getSubmittedSha(), List.of(), null,
                RegradeStatus.PENDING, null, null, List.of(), null, professorId, clock.instant(), null);
        regrades.insert(pending);
        if (overrides != null && currentRubric) {
            overrides.recordProfile(pending.regradeId(), inputs.currentProfileId(attempt));
        }
        if (overrides != null && references != null) {
            overrides.recordBugFix(pending.regradeId(), references);
        }
        if (overrides != null && refactoring != null) {
            overrides.recordRefactoring(pending.regradeId(), refactoring);
        }
        RegradeRequest request = new RegradeRequest(pending.regradeId(), attempt, files, tests, profile, references,
                refactoring, testsSha);
        regrades.record(pending.regradeId(), run(executor, request), clock.instant());
        return regrades.find(attemptId, pending.regradeId()).orElseThrow();
    }

    private List<FileContent> retestTests(AttemptEntity attempt, EvaluationProfile profile,
            BugFixEvaluationReferences references, RefactoringEvaluationReferences refactoring, String testsSha) {
        if (references != null || refactoring != null) {
            return testsOf(attempt, profile, references, refactoring);
        }
        return testsSha == null ? inputs.tests(attempt, profile) : inputs.testsAt(attempt, profile, testsSha);
    }

    private List<FileContent> testsOf(AttemptEntity attempt, EvaluationProfile profile,
            BugFixEvaluationReferences references, RefactoringEvaluationReferences refactoring) {
        if (references != null) {
            return inputs.testsFor(attempt, references);
        }
        return refactoring == null ? inputs.tests(attempt, profile) : inputs.testsFor(attempt, refactoring);
    }

    /**
     * Lists the re-corrections of an attempt, the newest first. A pending one past its wait is
     * declared lost on the way.
     * @param attemptId the attempt
     * @return the re-corrections
     */
    public List<AttemptRegrade> view(String attemptId) {
        Instant now = clock.instant();
        return regrades.findByAttempt(attemptId).stream()
                .map(regrade -> expireIfLost(attemptId, regrade, now)).toList();
    }

    /**
     * Reads one re-correction of an attempt.
     * @param attemptId the attempt
     * @param regradeId the re-correction
     * @return the re-correction
     * @throws RegradeNotFoundException if it is not part of the attempt
     */
    public AttemptRegrade find(String attemptId, UUID regradeId) {
        AttemptRegrade regrade = regrades.find(attemptId, regradeId)
                .orElseThrow(() -> new RegradeNotFoundException(regradeId.toString()));
        return expireIfLost(attemptId, regrade, clock.instant());
    }

    private CodeReview publishedReview(String attemptId, UUID codeReviewId) {
        if (codeReviewId == null) {
            throw invalid(PracticalErrorCode.VALIDATION_REQUIRED);
        }
        return reviews.findInAttempt(attemptId, codeReviewId)
                .filter(review -> review.state() == CodeReview.State.PUBLISHED)
                .orElseThrow(() -> invalid(PracticalErrorCode.VALIDATION_INVALID_VALUE));
    }

    private static RegradeValidationException invalid(PracticalErrorCode code) {
        return new RegradeValidationException(List.of(new FieldIssue(CODE_REVIEW_ID, code, Map.of())));
    }

    private AttemptRegrade expireIfLost(String attemptId, AttemptRegrade regrade, Instant now) {
        boolean waitedTooLong = regrade.requestedAt().plus(pendingWait).isBefore(now);
        if (regrade.status() != RegradeStatus.PENDING || !waitedTooLong) {
            return regrade;
        }
        if (regrades.markLost(regrade.regradeId(), now)) {
            return regrade.lost(now);
        }
        return regrades.find(attemptId, regrade.regradeId()).orElse(regrade);
    }

    /**
     * Runs the copy. A runner that throws or gives no outcome is recorded as ERROR, so the teacher
     * sees the failure instead of a re-correction that stays pending until it is declared lost.
     * @param executor the runner of the copies
     * @param request the copy and its inputs
     * @return the outcome of the runner, or ERROR when it failed
     */
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private static RegradeOutcome run(RegradeRunner executor, RegradeRequest request) {
        try {
            RegradeOutcome outcome = executor.run(request);
            return outcome == null ? RegradeOutcome.failed() : outcome;
        } catch (RuntimeException failure) {
            log.warn("The re-correction runner failed; the copy is recorded as ERROR", failure);
            return RegradeOutcome.failed();
        }
    }
}
