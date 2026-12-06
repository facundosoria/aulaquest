package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import java.time.Instant;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestAiAuthorizationBackoff;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.AdjustCommand;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.GradeView;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.ClosedCourseGuard;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentConflictException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentStaleException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentValidationException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeConflictException;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.AiReinference;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestBatch;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestCandidate;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestRubricMode;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItem;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemStatus;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestGradingKind;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemView;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestLlmPolicy;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestPlan;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestReasonCode;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;

import lombok.extern.slf4j.Slf4j;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Retest of the submitted attempts of a challenge after a professor changed its tests.
 *
 * <p>The professor chooses which attempts to run again, or all the ones graded with older tests. Each one
 * is queued, and a worker runs it through the teacher re-correction runners against the tests the challenge
 * has now. Nothing changes a grade until the professor confirms the whole batch once, after seeing how many
 * grades rise, fall or stay. Confirming appends each change as a grade revision, so the automatic correction
 * stays revision 1, the history is complete and the Motor receives {@code CHALLENGE_GRADE_RECTIFIED} through
 * the outbox, exactly as for a grade the professor adjusts by hand. An attempt whose grade the professor
 * already set by hand is never run again.
 *
 * <p>This phase covers attempts graded by the internal engine of a repository challenge. Attempts graded by
 * a global plan or by the AI evaluator, challenges that pin their own baselines, and attempts that were never
 * graded are listed and skipped with their reason.
 */
@Slf4j
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class ChallengeRetestService {

    /** Prefix of the reason that every grade revision of a retest carries. */
    private static final String ADJUSTMENT_PREFIX = "Retest after a change of the challenge tests (batch ";

    /** Who may touch the challenge and which of its attempts qualify. */
    private final RetestChallenges access;

    /** Persistence of the batches. */
    private final RetestRepository retests;

    /** Appends the grade revisions and queues the event for the Motor. */
    private final AttemptGradeAdjustmentService adjustments;

    /** Refuses to change the grade of a closed course. */
    private final ClosedCourseGuard closedCourse;

    /** Computes the grade of an attempt graded by a plan from its criteria. */
    private final PlanRetestGrader planGrader;

    /** Makes one confirmed item and its grade revision a single transaction. */
    private final TransactionTemplate transaction;

    /** Time source for the instants of the batch. */
    private final Clock clock;

    /**
     * Creates the service.
     * @param challengeAccess who may touch the challenge and which of its attempts qualify
     * @param retestRepository persistence of the batches
     * @param adjustmentService appends the grade revisions
     * @param closedCourseGuard refuses the grades of a closed course
     * @param planRetestGrader computes the grade of an attempt graded by a plan from its criteria
     * @param transactionTemplate transaction around one confirmed item
     * @param timeSource time source
     */
    public ChallengeRetestService(RetestChallenges challengeAccess, RetestRepository retestRepository,
            AttemptGradeAdjustmentService adjustmentService, ClosedCourseGuard closedCourseGuard,
            PlanRetestGrader planRetestGrader, TransactionTemplate transactionTemplate, Clock timeSource) {
        this.access = challengeAccess;
        this.retests = retestRepository;
        this.adjustments = adjustmentService;
        this.closedCourse = closedCourseGuard;
        this.planGrader = planRetestGrader;
        this.transaction = transactionTemplate;
        this.clock = timeSource;
    }

    /**
     * Lists the submitted attempts of a challenge, saying which ones were graded with other tests than the
     * ones the challenge has now and which can be run again.
     * @param challengeId the challenge
     * @param callerId the person who asks, who must teach the cohort of the challenge
     * @return the submitted attempts, oldest first
     * @throws PracticalChallengeNotFoundException if the challenge does not exist or the caller cannot see it
     */
    public List<RetestCandidate> candidates(String challengeId, String callerId) {
        return access.candidates(access.viewable(challengeId, callerId));
    }

    /**
     * Lists the candidates of a challenge as the client asked: filtered, ordered and, when it asked for a page, cut
     * into pages. The plan and the batch request do not use this: they keep reading the whole list.
     * @param challengeId the challenge
     * @param callerId the caller, who must teach the cohort of the challenge
     * @param query the page, order and filters the client asked
     * @return the candidates that match, as one page
     * @throws PracticalChallengeNotFoundException if the challenge does not exist or the caller cannot see it
     */
    public RetestCandidatePage candidatePage(String challengeId, String callerId, RetestCandidateQuery query) {
        return query.pageOf(candidates(challengeId, callerId));
    }

    /**
     * Queues a batch. The attempts are the ones named, or, when none is named, every eligible attempt that was
     * graded with other tests than the current ones. A repeated request with the same key and the same body
     * answers with the batch it created.
     * @param challengeId the challenge
     * @param callerId the professor who asks, who must be able to edit the challenge in its cohort
     * @param requested the attempts, the reason and the idempotency key; the policy and rubric mode are decided here
     * @return the batch, new or the one the key already created
     * @throws RuntimeException a {@code RegradeValidationException} if the reason, the key or the attempts are invalid
     * @throws RegradeConflictException if the challenge has no tests version, the key was used with another
     *         body, or there is nothing to run
     * @throws EvidenceAttemptNotFoundException if a named attempt is not a submitted attempt of the challenge
     */
    public RetestBatch request(String challengeId, String callerId, RetestRequestCommand requested) {
        PracticalChallengeEntity challenge = access.editable(challengeId, callerId);
        RetestRequestCommand asked = withReason(requested, access.publishedRevision(challenge));
        RetestRequestRules.validate(asked);
        List<RetestCandidate> all = access.candidates(challenge);
        RetestRequestCommand command = decided(asked, all);
        String testsSha = access.targetTestsSha(challenge);
        if (testsSha == null || testsSha.isBlank()) {
            throw new RegradeConflictException("The challenge has no tests version to run the attempts against.");
        }
        access.requestBaselineIfNeeded(challenge);
        String hash = RetestRequestRules.hashOf(command, testsSha);
        var existing = replayOf(challengeId, command.idempotencyKey(), hash);
        if (existing.isPresent()) {
            return existing.get();
        }
        List<RetestCandidate> selected = RetestChallenges.select(all, command.attemptIds(),
                command.effectiveRubricMode());
        if (selected.isEmpty()) {
            throw new RegradeConflictException("There is no attempt to run again.");
        }
        RetestBatch batch = new RetestBatch(UUID.randomUUID(), challenge.getOrganizationId(), challengeId, testsSha,
                command.reason().trim(), callerId, clock.instant(), command.idempotencyKey(), hash,
                command.effectivePolicy(), command.effectiveRubricMode(), null, null);
        List<RetestItem> items = selected.stream().map(candidate -> itemOf(batch, candidate)).toList();
        try {
            transaction.executeWithoutResult(status -> {
                retests.insertBatch(batch);
                retests.insertItems(items);
            });
        } catch (DataIntegrityViolationException duplicate) {
            // A concurrent request with the same key committed first: answer with its batch.
            return replayOf(challengeId, command.idempotencyKey(), hash).orElseThrow(() -> duplicate);
        }
        log.info("Retest batch {} queued {} attempt(s) of challenge {} in organization {}", batch.batchId(),
                selected.size(), challengeId, batch.organizationId());
        return batch;
    }

    /**
     * Gives the request the reason the system writes when the professor sent none, so asking never needs a motive
     * typed by hand. A reason that was sent is kept as it is and validated like before.
     * @param asked what the professor asked
     * @param publishedRevision the newest published revision of the challenge, or null when it was never published
     * @return the request with a reason
     */
    static RetestRequestCommand withReason(RetestRequestCommand asked, Integer publishedRevision) {
        if (asked.reason() != null && !asked.reason().isBlank()) {
            return asked;
        }
        String reason = publishedRevision == null ? "Challenge edited" : "Revision " + publishedRevision + " published";
        return new RetestRequestCommand(asked.attemptIds(), reason, asked.idempotencyKey(), asked.llmPolicy(),
                asked.rubricMode());
    }

    /**
     * Finds the batch an idempotency key already created.
     * @param challengeId the challenge
     * @param key the idempotency key
     * @param hash the hash of the current request
     * @return the batch of the key, or empty when the key was never used
     * @throws RegradeConflictException if the key was used with another request
     */
    private Optional<RetestBatch> replayOf(String challengeId, String key, String hash) {
        Optional<RetestBatch> existing = retests.findBatchByKey(challengeId, key);
        if (existing.isPresent() && !existing.get().requestHash().equals(hash)) {
            throw new RegradeConflictException("The idempotency key was already used with another request.");
        }
        return existing;
    }

    /**
     * The system decides what a batch runs, so the professor never has to: the AI criteria of an attempt graded by
     * a plan are scored again only where its sandbox facts change (asking for the batch authorizes that spend), and
     * an attempt graded with another rubric than the challenge has now is graded with the current one. What the
     * client sent for those two choices is ignored.
     * @param asked what the professor asked
     * @param candidates the submitted attempts of the challenge
     * @return the request with the decided policy and rubric mode
     */
    static RetestRequestCommand decided(RetestRequestCommand asked, List<RetestCandidate> candidates) {
        return new RetestRequestCommand(asked.attemptIds(), asked.reason(), asked.idempotencyKey(),
                RetestLlmPolicy.REINFER_CHANGED, rubricModeFor(asked.attemptIds(), candidates));
    }

    private static RetestRubricMode rubricModeFor(List<String> attemptIds, List<RetestCandidate> candidates) {
        Set<String> named = attemptIds == null ? null : new HashSet<>(attemptIds);
        boolean anotherRubric = candidates.stream()
                .filter(candidate -> named == null ? candidate.eligible() : named.contains(candidate.attemptId()))
                .anyMatch(RetestCandidate::rubricOutdated);
        return anotherRubric ? RetestRubricMode.CURRENT : RetestRubricMode.PINNED;
    }

    /**
     * Tells what a retest of the challenge would run if the professor asked for it now, for every outdated
     * submission: which only run again in the sandbox, which may also need the AI evaluator and the most calls that
     * could take, and how many are left out and why. Nothing is stored or started.
     * @param challengeId the challenge
     * @param callerId the person who asks, who must teach the cohort of the challenge
     * @return the plan
     * @throws PracticalChallengeNotFoundException if the challenge does not exist or the caller cannot see it
     */
    public RetestPlan plan(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = access.viewable(challengeId, callerId);
        return planOf(challenge, access.candidates(challenge), true);
    }

    /**
     * Counts what a batch for all would take from the candidates of a challenge. A challenge with no tests version
     * to run against takes nothing, since asking for the batch would be refused.
     * @param challenge the challenge
     * @param candidates its submitted attempts
     * @param withAiCalls whether to read the plans of the submissions graded by one for the AI ceiling
     * @return the plan
     */
    public RetestPlan planOf(PracticalChallengeEntity challenge, List<RetestCandidate> candidates,
            boolean withAiCalls) {
        String testsSha = access.targetTestsSha(challenge);
        if (testsSha == null || testsSha.isBlank()) {
            return new RetestPlan(access.publishedRevision(challenge), 0, 0, 0, 0, Map.of());
        }
        List<RetestCandidate> selected = RetestChallenges.select(candidates, null, rubricModeFor(null, candidates));
        int mayNeedAi = 0;
        int maxAiCalls = 0;
        for (RetestCandidate candidate : selected) {
            if (candidate.gradingKind() == RetestGradingKind.PLAN) {
                mayNeedAi++;
                maxAiCalls += withAiCalls ? planGrader.maxAiCalls(candidate.attemptId()) : 0;
            }
        }
        Map<RetestReasonCode, Integer> skipped = new EnumMap<>(RetestReasonCode.class);
        for (RetestCandidate candidate : candidates) {
            if (!candidate.eligible() && candidate.skipReason() != null
                    && (candidate.outdated() || candidate.rubricOutdated())) {
                skipped.merge(candidate.skipReason(), 1, Integer::sum);
            }
        }
        return new RetestPlan(access.publishedRevision(challenge), selected.size(), selected.size() - mayNeedAi,
                mayNeedAi, maxAiCalls, skipped);
    }

    /**
     * Reads a batch with its items assessed and its summary, without any access check: the caller already did it.
     * @param batch the batch
     * @return the batch, its items and its summary
     */
    public BatchView viewOf(RetestBatch batch) {
        List<RetestItemView> items = retests.findItems(batch.batchId()).stream()
                .map(view -> planGrader.assess(batch.llmPolicy(), view)).toList();
        return new BatchView(batch, items, RetestSummary.of(items));
    }

    /**
     * Reads a batch with the outcome of each attempt and the summary the professor decides on.
     * @param challengeId the challenge
     * @param batchId the batch
     * @param callerId the person who asks, who must teach the cohort of the challenge
     * @return the batch, its items and its summary
     * @throws PracticalChallengeNotFoundException if the challenge or the batch is not found for the caller
     */
    public BatchView view(String challengeId, UUID batchId, String callerId) {
        access.viewable(challengeId, callerId);
        RetestBatch batch = retests.findBatch(challengeId, batchId)
                .orElseThrow(() -> new PracticalChallengeNotFoundException(challengeId));
        List<RetestItemView> items = retests.findItems(batchId).stream()
                .map(view -> planGrader.assess(batch.llmPolicy(), view)).toList();
        return new BatchView(batch, items, RetestSummary.of(items));
    }

    /**
     * Lists the batches of a challenge, the newest first.
     * @param challengeId the challenge
     * @param callerId the person who asks, who must teach the cohort of the challenge
     * @return the batches
     * @throws PracticalChallengeNotFoundException if the challenge does not exist or the caller cannot see it
     */
    public List<RetestBatch> batches(String challengeId, String callerId) {
        access.viewable(challengeId, callerId);
        return retests.findBatches(challengeId);
    }

    /**
     * Authorizes the spend of the AI evaluator for the attempts graded by a plan whose AI criteria must be scored
     * again, which is the one thing a batch never does by itself. The number of calls is known only once the
     * sandbox answered, so the professor sees it in the summary (`awaiting_ai`, `ai_calls`) and decides. Each
     * attempt then gets its own retest run of the plan, which scores the criteria through the same ledger, budget
     * and safety review as the original grading. Asking again changes nothing for the attempts already started.
     * @param challengeId the challenge
     * @param batchId the batch, which must have asked for the policy {@code REINFER_CHANGED}
     * @param callerId the professor who authorizes the spend, who must be able to edit the challenge in its cohort
     * @return the batch with the state of each reinference
     * @throws PracticalChallengeNotFoundException if the challenge or the batch is not found for the caller
     * @throws RegradeConflictException if the batch did not ask to score the AI criteria again, or is confirmed
     */
    public BatchView authorizeAi(String challengeId, UUID batchId, String callerId) {
        access.editable(challengeId, callerId);
        BatchView current = view(challengeId, batchId, callerId);
        if (current.batch().llmPolicy() != RetestLlmPolicy.REINFER_CHANGED) {
            throw new RegradeConflictException("The batch did not ask to score the AI criteria again.");
        }
        if (current.batch().isConfirmed()) {
            throw new RegradeConflictException("The batch is already confirmed.");
        }
        authorizeAwaiting(current, callerId, null);
        return view(challengeId, batchId, callerId);
    }

    /**
     * Starts the reinference of every attempt of an open batch that waits for it, on behalf of the professor who
     * asked for the batch: asking for a retest is the authorization of its AI spend, whose maximum the professor
     * saw before asking. The worker calls it on every pass, so an attempt is scored as soon as its sandbox run
     * says the AI criteria must be scored again.
     * @param batch the open batch that scores the AI criteria again
     * @return how many attempts started their reinference
     */
    public int authorizeOnBehalfOfRequester(RetestBatch batch) {
        if (batch.isConfirmed() || batch.llmPolicy() != RetestLlmPolicy.REINFER_CHANGED) {
            return 0;
        }
        Instant now = clock.instant();
        Set<UUID> due = retests.findItemsDueForAiAuthorization(batch.batchId(), now);
        if (due.isEmpty()) {
            return 0;
        }
        return authorizeAwaiting(viewOf(batch), batch.requestedBy(), due);
    }

    /**
     * Starts the reinference of the attempts of a batch that wait for it.
     * @param current the batch with its items assessed
     * @param authorizedBy who authorizes the spend
     * @param due the items the worker may try now, or null for the manual route, which tries every waiting item and
     *        never backs off
     * @return how many attempts started their reinference
     */
    private int authorizeAwaiting(BatchView current, String authorizedBy, Set<UUID> due) {
        int started = 0;
        UUID batchId = current.batch().batchId();
        for (RetestItemView view : current.items()) {
            if (view.ai() == null || !view.ai().awaitsAuthorization()
                    || due != null && !due.contains(view.item().itemId())) {
                continue;
            }
            if (!planGrader.authorize(view, authorizedBy)) {
                reportUnauthorized(batchId, view, due != null);
                continue;
            }
            started++;
            log.info("Retest batch {} item {} for attempt {} (organization {}) authorized the AI spend: {} call(s)",
                    batchId, view.item().itemId(), view.item().attemptId(), view.item().organizationId(),
                    view.ai().calls());
        }
        return started;
    }

    private void reportUnauthorized(UUID batchId, RetestItemView view, boolean byWorker) {
        if (!byWorker) {
            log.warn("Retest {}: the AI criteria of attempt {} cannot be scored again", batchId,
                    view.item().attemptId());
            return;
        }
        int failed = retests.recordAiAuthorizationFailure(view.item().itemId(), clock.instant());
        if (RetestAiAuthorizationBackoff.exhausted(failed)) {
            log.warn("Retest {}: gave up starting the AI reinference of attempt {} after {} tries (missing plan facts"
                    + " or evidence); the professor can still authorize it by hand", batchId, view.item().attemptId(),
                    failed);
        } else {
            log.debug("Retest {}: the AI reinference of attempt {} could not start (try {})", batchId,
                    view.item().attemptId(), failed);
        }
    }

    /**
     * Puts a failed attempt of a batch back in the queue, so a transient failure does not force the professor to
     * ask for a new batch. Only an item that failed for a reason a retry can change is accepted; a conflict keeps
     * the batch as it is.
     * @param challengeId the challenge
     * @param batchId the batch
     * @param attemptId the attempt of the item to run again
     * @param callerId the professor who asks, who must be able to edit the challenge in its cohort
     * @return the batch with the item queued again
     * @throws PracticalChallengeNotFoundException if the challenge or the batch is not found for the caller
     * @throws RegradeConflictException if the batch is confirmed or the item did not fail for a retryable reason
     */
    public BatchView retry(String challengeId, UUID batchId, String attemptId, String callerId) {
        access.editable(challengeId, callerId);
        BatchView current = view(challengeId, batchId, callerId);
        if (current.batch().isConfirmed()) {
            throw new RegradeConflictException("A confirmed batch cannot be retried.");
        }
        RetestItemView item = current.items().stream()
                .filter(view -> view.item().attemptId().equals(attemptId))
                .findFirst()
                .orElseThrow(() -> new EvidenceAttemptNotFoundException(attemptId));
        if (item.item().status() != RetestItemStatus.FAILED || !retryable(item.item().reasonCode())) {
            throw new RegradeConflictException("Only an item that failed for a transient reason can be retried.");
        }
        if (!retests.requeue(item.item().itemId())) {
            throw new RegradeConflictException("The item is no longer failed.");
        }
        return view(challengeId, batchId, callerId);
    }

    private static boolean retryable(RetestReasonCode reason) {
        return reason == RetestReasonCode.DISPATCH_FAILED || reason == RetestReasonCode.RUN_FAILED
                || reason == RetestReasonCode.AI_UNAVAILABLE;
    }

    /**
     * Confirms the grades of a batch once, with one action for all the attempts. Every attempt with a new
     * grade gets it as the next grade revision, except the ones the professor excludes, the ones whose grade
     * changed after the batch was asked and the ones whose course is closed. The batch must be finished.
     * Confirming it again answers with the same batch and changes nothing.
     * @param challengeId the challenge
     * @param batchId the batch
     * @param callerId the professor who confirms, who must be able to edit the challenge in its cohort
     * @param excludedAttemptIds attempts of the batch to leave out, may be empty
     * @return the batch with the final state of each attempt
     * @throws PracticalChallengeNotFoundException if the challenge or the batch is not found for the caller
     * @throws EvidenceAttemptNotFoundException if an excluded attempt is not in the batch
     * @throws RegradeConflictException if some attempt is still waiting or running
     */
    public BatchView confirm(String challengeId, UUID batchId, String callerId, Set<String> excludedAttemptIds) {
        access.editable(challengeId, callerId);
        BatchView current = view(challengeId, batchId, callerId);
        if (current.batch().isConfirmed()) {
            return current;
        }
        if (current.summary().awaitingAi() > 0) {
            throw new RegradeConflictException("The AI evaluator has to score " + current.summary().aiCalls()
                    + " criteria again. Authorize it before confirming the batch.");
        }
        if (!current.summary().finished()) {
            throw new RegradeConflictException("The batch is still running. Confirm it when every attempt finished.");
        }
        Set<String> excluded = excludedAttemptIds == null ? Set.of() : excludedAttemptIds;
        Set<String> inBatch = new HashSet<>();
        current.items().forEach(view -> inBatch.add(view.item().attemptId()));
        excluded.stream().filter(attemptId -> !inBatch.contains(attemptId)).findFirst().ifPresent(attemptId -> {
            throw new EvidenceAttemptNotFoundException(attemptId);
        });
        for (RetestItemView view : current.items()) {
            if (view.item().status() == RetestItemStatus.DISPATCHED) {
                settle(current.batch(), view, callerId, excluded.contains(view.item().attemptId()));
            }
        }
        if (retests.confirm(batchId, callerId, clock.instant())) {
            log.info("Retest batch {} confirmed by {} in organization {}", batchId, callerId,
                    current.batch().organizationId());
        }
        return view(challengeId, batchId, callerId);
    }

    private void settle(RetestBatch batch, RetestItemView view, String callerId, boolean excluded) {
        UUID itemId = view.item().itemId();
        if (view.item().gradingKind() == RetestGradingKind.FIRST
                || (view.item().gradingKind() == RetestGradingKind.PLAN && view.item().previousQuality() == null)) {
            settleFirst(batch, view);
        } else if (excluded) {
            retests.move(itemId, RetestItemStatus.DISPATCHED, RetestItemStatus.EXCLUDED, null, null);
        } else if (!view.hasProposal()) {
            boolean unavailable = view.ai() != null && view.ai().state() == AiReinference.State.UNAVAILABLE;
            RetestReasonCode reason = RetestReasonCode.RUN_FAILED;
            if (unavailable) {
                reason = RetestReasonCode.AI_UNAVAILABLE;
            }
            log.warn("Retest {} item {} for attempt {} has no proposal: run {}, error {}, correction {}, AI {}; "
                            + "marked {}", batch.batchId(), itemId, view.item().attemptId(), view.regradeStatus(),
                    view.regradeErrorReason(), view.correctionStatus(), aiStateOf(view), reason);
            retests.moveWithDetail(itemId, RetestItemStatus.DISPATCHED, RetestItemStatus.FAILED, reason, null,
                    "run=" + valueOf(view.regradeStatus()) + ", error=" + valueOf(view.regradeErrorReason())
                            + ", correction=" + valueOf(view.correctionStatus()) + ", ai=" + aiStateOf(view));
        } else {
            try {
                transaction.executeWithoutResult(status -> apply(batch, view, callerId));
            } catch (AdjustmentRefused refused) {
                settleRefused(batch, view, refused.refusal());
            }
        }
    }

    /**
     * Closes an item whose first grade comes from the ordinary pipeline. There is nothing to confirm: the grade was
     * announced when its correction finished, so the item is only marked as graded or failed.
     * @param batch the batch of the item
     * @param view the item, whose correction already finished
     */
    private void settleFirst(RetestBatch batch, RetestItemView view) {
        if (view.isFirstGraded()) {
            retests.move(view.item().itemId(), RetestItemStatus.DISPATCHED, RetestItemStatus.GRADED, null, null);
        } else if (view.isFirstGradeFailed()) {
            log.warn("Retest {} item {} for attempt {} did not get its first grade: correction {}; marked RUN_FAILED",
                    batch.batchId(), view.item().itemId(), view.item().attemptId(), view.correctionStatus());
            retests.moveWithDetail(view.item().itemId(), RetestItemStatus.DISPATCHED, RetestItemStatus.FAILED,
                    RetestReasonCode.RUN_FAILED, null, "correction=" + valueOf(view.correctionStatus()));
        }
    }

    private void apply(RetestBatch batch, RetestItemView view, String callerId) {
        RetestItem item = view.item();
        String attemptId = item.attemptId();
        if (isClosed(attemptId)) {
            retests.moveWithDetail(item.itemId(), RetestItemStatus.DISPATCHED, RetestItemStatus.CONFLICT,
                    RetestReasonCode.COURSE_CLOSED, null, "the course of the attempt is closed");
            return;
        }
        GradeView grade = adjustments.view(attemptId);
        BigDecimal proposed = view.proposedQuality();
        if (grade.currentRevision() != item.previousRevision()
                || grade.currentQuality() == null || grade.currentQuality().compareTo(item.previousQuality()) != 0) {
            retests.moveWithDetail(item.itemId(), RetestItemStatus.DISPATCHED, RetestItemStatus.SUPERSEDED,
                    RetestReasonCode.GRADE_CHANGED, null, "the grade changed since the batch was asked");
            return;
        }
        if (proposed.compareTo(grade.currentQuality()) == 0) {
            retests.move(item.itemId(), RetestItemStatus.DISPATCHED, RetestItemStatus.UNCHANGED, null, null);
            return;
        }
        if (Boolean.FALSE.equals(grade.requiredMinimumsMet())) {
            retests.moveWithDetail(item.itemId(), RetestItemStatus.DISPATCHED, RetestItemStatus.CONFLICT,
                    RetestReasonCode.MINIMUMS_NOT_MET, null, "the attempt failed a required minimum of its global plan");
            return;
        }
        GradeAdjustment adjustment;
        try {
            // The revision is checked again under the attempt lock, because the read above holds none.
            adjustment = adjustments.adjustIfCurrent(attemptId, callerId,
                    new AdjustCommand(proposed, adjustmentReason(batch), null, false), item.previousRevision(),
                    GradeAdjustmentOrigin.RETEST);
        } catch (GradeAdjustmentConflictException | GradeAdjustmentValidationException refused) {
            // The adjustment joined this transaction and marked it rollback-only, so the outcome is written by
            // settle() once the transaction is over.
            throw new AdjustmentRefused(refused);
        }
        if (!retests.move(item.itemId(), RetestItemStatus.DISPATCHED, RetestItemStatus.APPLIED, null,
                adjustment.adjustmentId())) {
            // Another confirmation settled the item first: roll back the revision this one appended.
            throw new IllegalStateException("Retest item " + item.itemId() + " left DISPATCHED concurrently.");
        }
        log.info("Retest batch {} item {} for attempt {} (organization {}) applied grade {} with adjustment {}",
                batch.batchId(), item.itemId(), attemptId, item.organizationId(), proposed,
                adjustment.adjustmentId());
    }

    /**
     * Writes the outcome of an adjustment the grade service refused, outside the transaction it rolled back.
     * @param batch the batch
     * @param view the item
     * @param refused what the grade service refused with
     */
    private void settleRefused(RetestBatch batch, RetestItemView view, RuntimeException refused) {
        UUID itemId = view.item().itemId();
        if (refused instanceof GradeAdjustmentStaleException) {
            // A false result means another confirmation already settled the item, which is the outcome wanted.
            retests.moveWithDetail(itemId, RetestItemStatus.DISPATCHED, RetestItemStatus.SUPERSEDED,
                    RetestReasonCode.GRADE_CHANGED, null, "the grade changed under the attempt lock");
            return;
        }
        log.warn("Retest {} item {}: the grade of attempt {} was not changed: {}", batch.batchId(), itemId,
                view.item().attemptId(), refused.toString());
        retests.moveWithDetail(itemId, RetestItemStatus.DISPATCHED, RetestItemStatus.CONFLICT,
                RetestReasonCode.ADJUSTMENT_REFUSED, null, refused.toString());
    }

    /** Carries a refusal of the grade service out of the transaction it rolled back. */
    private static final class AdjustmentRefused extends RuntimeException {
        @java.io.Serial
        private static final long serialVersionUID = 1L;

        AdjustmentRefused(RuntimeException cause) {
            super(cause);
        }

        RuntimeException refusal() {
            return (RuntimeException) getCause();
        }
    }

    /**
     * Tells whether the course of the attempt is closed. A course service that cannot answer is not hidden:
     * the confirmation stops with its own unavailable answer, and the attempts already settled stay settled.
     * @param attemptId the attempt
     * @return true only when the course service reports the course as closed
     */
    private boolean isClosed(String attemptId) {
        String cohort = retests.findCohort(attemptId).orElse(null);
        try {
            closedCourse.assertOpen(cohort);
            return false;
        } catch (GradeAdjustmentConflictException closed) {
            return true;
        }
    }

    private static String aiStateOf(RetestItemView view) {
        return view.ai() == null ? "none" : view.ai().state().name();
    }

    private static String valueOf(Object value) {
        return value == null ? "none" : value.toString();
    }

    private static String adjustmentReason(RetestBatch batch) {
        String text = ADJUSTMENT_PREFIX + batch.batchId() + "): " + batch.reason();
        return text.length() <= RetestRequestRules.MAX_REASON ? text
                : text.substring(0, RetestRequestRules.MAX_REASON);
    }

    private static RetestItem itemOf(RetestBatch batch, RetestCandidate candidate) {
        if (!candidate.eligible()) {
            return RetestItem.skipped(batch, candidate.attemptId(), candidate.gradingKind(), candidate.skipReason());
        }
        return candidate.gradingKind() == RetestGradingKind.FIRST
                ? RetestItem.queuedFirst(batch, candidate.attemptId())
                : RetestItem.queued(batch, candidate.attemptId(), candidate.gradingKind(),
                        candidate.currentQuality(), candidate.currentRevision());
    }

    /**
     * A batch as the professor reads it.
     *
     * @param batch the batch
     * @param items its attempts with the outcome of their runs
     * @param summary the counts the professor decides on
     */
    public record BatchView(RetestBatch batch, List<RetestItemView> items, RetestSummary summary) {
    }
}
