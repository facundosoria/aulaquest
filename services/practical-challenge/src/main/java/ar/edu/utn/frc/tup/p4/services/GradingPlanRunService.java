package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelectionPolicy;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.PlanInferenceAdmission;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanLimits;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanLlmResultEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingInferenceEntity;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionType;
import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanConflictException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ExecutionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanAttemptPinJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunItemJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.TeacherCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanLlmResultJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Durable tier barriers and fenced deterministic acceptance, never an academic publisher.
 * Callers evaluate outside these short transactions. No scheduler or productive pin is enabled here.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.AvoidDuplicateLiterals"})
public class GradingPlanRunService {
    /** Internal codec; original documents are never renormalized on continuation. */
    private static final JsonMapper JSON = JsonMapper.builder().build();
    /** Lost local handoff lease, not an LLM polling cadence. */
    private static final Duration LEASE = Duration.ofSeconds(30);
    /** Persisted accepted-score precision; reject rather than round higher precision. */
    private static final int SCORE_SCALE = 12;
    /** Live gates and the pinned-plan budget, without a gate of its own. */
    private static final PlanInferenceAdmission ADMISSION = new PlanInferenceAdmission();
    /** Attempt lock is always first. */
    private final AttemptJpaRepository attempts;
    /** Original capture, never current selection. */
    private final GradingPlanAttemptPinJpaRepository pins;
    /** Immutable content. */
    private final GradingPlanVersionJpaRepository versions;
    /** Exactly correlated execution. */
    private final ExecutionJpaRepository executions;
    /** Durable run and lock. */
    private final GradingPlanRunJpaRepository runs;
    /** Persisted tier barrier and claims. */
    private final GradingPlanRunItemJpaRepository items;
    /** Existing academic teacher authority. */
    private final TeacherCorrectionJpaRepository teacherCorrections;
    /** INSERT-only allocation and fresh managed state under locks. */
    private final EntityManager em;
    /** Shared inference ownership, never a provider dispatch or academic publisher. */
    private final GradingPlanLlmReservationService llmReservations;
    /** Private accepted components, never academic feedback. */
    private final GradingPlanLlmResultJpaRepository llmResults;
    /** Inference locks follow attempt/run locks. */
    private final LlmGradingInferenceJpaRepository inferences;
    /** Revalidates the exact retained request and completed output. */
    private final LlmGradingInferenceStore inferenceStore;
    /** Corrects a provisional grade when its pending AI item answers after publication. */
    private final GradingPlanRectificationService rectification;
    /** Published feedback, whose publication instant is the correction boundary of the run. */
    private final ar.edu.utn.frc.tup.p4.repositories.LlmGradingFeedbackJpaRepository feedback;
    /** Starts the retention of an inference that was accepted after the publication. */
    private final LlmGradingRetentionService retention;

    /**
     * Whether the original plan owns this attempt, without allocating any work.
     * @param attemptId attempt identity
     * @return true when the attempt has an original plan pin
     */
    public boolean includes(String attemptId) {
        return pins.existsById(attemptId);
    }

    /**
     * Creates only the original frozen-delivery run, or returns that exact run on replay.
     * @param attemptId already pinned attempt
     * @param executionId exact completed SUBMIT execution
     * @param now allocation instant
     * @return stable run identity
     */
    @Transactional
    public UUID start(String attemptId, UUID executionId, Instant now) {
        var attempt = lockAttempt(attemptId);
        var pin = pins.findById(attemptId).orElseThrow(() -> conflict("The attempt has no original plan pin"));
        var execution = executions.findById(executionId).orElseThrow(() -> conflict("The submission execution is unavailable"));
        if (!attemptId.equals(execution.getAttempt().getId()) || execution.getType() != ExecutionType.SUBMIT
                || execution.getStatus() != ExecutionStatus.DONE || attempt.getSubmissionDatetime() == null
                || attempt.getSubmittedSha() == null || !attempt.getSubmittedSha().matches("[a-f0-9]{40}")
                || attempt.getFrozenStatement() == null || attempt.getFrozenLanguage() == null) {
            throw conflict("A correlated completed execution and frozen requirements are required");
        }
        var prior = runs.findByAttemptId(attemptId);
        if (prior.isPresent()) {
            var run = prior.orElseThrow();
            if (!run.getExecutionId().equals(executionId) || !run.getSubmittedSha().equals(attempt.getSubmittedSha())) {
                throw conflict("The original grading run cannot be replaced by another delivery");
            }
            return run.getId();
        }
        var version = versions.findById(pin.getPlanVersionId()).filter(value ->
                value.getChallengeId().equals(attempt.getPracticalChallenge().getId()))
                .orElseThrow(() -> conflict("The original plan owner is invalid"));
        var document = JSON.readValue(version.getDocumentContent(), GradingPlanDocument.class);
        if (!document.language().name().equals(attempt.getFrozenLanguage())) {
            throw conflict("The pinned language does not match the frozen delivery");
        }
        var run = new GradingPlanRunEntity(pin, executionId, attempt.getSubmittedSha(), now);
        em.persist(run);
        document.items().forEach(item -> em.persist(new GradingPlanRunItemEntity(run, item.itemId(), now)));
        if (teacherCorrections.existsByAttemptId(attemptId)) {
            run.transition(GradingPlanRunEntity.State.SUPERSEDED_BY_TEACHER, null);
        }
        em.flush();
        return run.getId();
    }

    /**
     * Starts the run that scores the criteria of an attempt again for a retest. The criteria that are already
     * known (the deterministic ones, measured by the re-correction, and the AI ones whose input did not change)
     * are stored as accepted, and only the others wait for the ordinary tiers, claims and ledger.
     *
     * <p>It keeps the plan version, the execution and the frozen delivery of the original run, so every identity
     * the shared ledger checks is the original one, and it is never published: see
     * {@link GradingPlanRunEntity.Kind#RETEST}. Asking twice for the same re-correction returns the same run.
     * @param originalRunId the original run of the attempt
     * @param regradeId the re-correction whose sandbox facts the pending criteria are scored against
     * @param seeds what is known of every criterion of the plan
     * @param now allocation instant
     * @return stable identity of the retest run
     */
    @Transactional
    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    public UUID startRetest(UUID originalRunId, UUID regradeId, List<RetestSeed> seeds, Instant now) {
        String attemptId = runs.findAttemptIdentity(originalRunId)
                .orElseThrow(() -> conflict("The original grading run is unavailable"));
        lockAttempt(attemptId);
        var original = runs.findLocked(originalRunId).orElseThrow();
        em.refresh(original, LockModeType.PESSIMISTIC_WRITE);
        var prior = runs.findByRetestRegradeId(regradeId);
        if (prior.isPresent()) {
            return prior.orElseThrow().getId();
        }
        if (original.isRetest() || original.getState() != GradingPlanRunEntity.State.PUBLISHED) {
            throw conflict("Only the published original run of an attempt can be scored again");
        }
        var run = GradingPlanRunEntity.retestOf(original, regradeId, now);
        em.persist(run);
        var planItems = policy(run).items();
        var byId = new java.util.HashMap<String, RetestSeed>();
        seeds.forEach(seed -> byId.put(seed.itemId(), seed));
        if (byId.size() != seeds.size() || planItems.size() != seeds.size()
                || !planItems.stream().allMatch(item -> byId.containsKey(item.itemId()))) {
            throw conflict("The seeds of a retest run must cover exactly the criteria of its plan");
        }
        for (var item : planItems) {
            var row = new GradingPlanRunItemEntity(run, item.itemId(), now);
            seed(row, byId.get(item.itemId()));
            em.persist(row);
        }
        em.flush();
        schedule(run, rows(run), policy(run));
        em.flush();
        return run.getId();
    }

    private static void seed(GradingPlanRunItemEntity row, RetestSeed seed) {
        switch (seed.state()) {
            case EVALUATED -> row.evaluate(Objects.requireNonNull(seed.score()));
            case NOT_APPLICABLE -> row.notApplicable("RETEST_SEED");
            case WAITING_TIER -> { }
            default -> throw conflict("A retest seed is accepted, not applicable or pending");
        }
    }

    /**
     * Reads how far a retest run got, for the retest batch that waits for it.
     * @param runId the retest run
     * @return its state and, when every criterion is resolved, the grade its criteria compute
     */
    @Transactional(readOnly = true)
    public RetestProgress retestProgress(UUID runId) {
        var run = runs.findById(runId).orElseThrow(() -> conflict("The grading run is unavailable"));
        if (!run.isRetest()) {
            throw conflict("Only a retest run reports a proposal");
        }
        var grade = run.getState() == GradingPlanRunEntity.State.READY_TO_PUBLISH
                ? calculated(runId).map(GradingPlanCalculator.CalculatedGrade::automaticGrade) : Optional.<BigDecimal>empty();
        return new RetestProgress(run.getState(), grade);
    }

    /**
     * Claims one required item in the earliest unfinished tier, regardless of failed minima.
     * @param runId original run
     * @param now claim instant
     * @return work identity; an expired lease reuses its operation and gets a new token
     */
    @Transactional
    public Optional<Claim> claimNext(UUID runId, Instant now) {
        return claimNext(runId, now, Set.of(GradingPlan.Source.values()));
    }

    /**
     * Claims the next eligible item of an allowed source.
     * @param runId original run
     * @param now claim instant
     * @param allowed sources this caller can evaluate
     * @return the claim, or empty when the next tier holds only other sources
     */
    @Transactional
    public Optional<Claim> claimNext(UUID runId, Instant now, Set<GradingPlan.Source> allowed) {
        var run = locked(runId);
        if (!automatic(run)) {
            return Optional.empty();
        }
        var rows = rows(run);
        var policy = policy(run);
        var tier = policy.nextTier(rows.stream().map(GradingPlanRunItemEntity::result).toList());
        var eligible = tier.stream().filter(item -> allowed.contains(item.source()))
                .map(item -> rows.stream().filter(value -> value.getItemId().equals(item.itemId()))
                .findFirst().orElseThrow()).filter(row -> eligible(row, now)).findFirst();
        if (eligible.isEmpty()) {
            schedule(run, rows, policy);
            return Optional.empty();
        }
        var row = eligible.orElseThrow();
        var source = tier.stream().filter(item -> item.itemId().equals(row.getItemId())).findFirst().orElseThrow().source();
        UUID token = UUID.randomUUID();
        row.claim(token, now.plus(LEASE));
        schedule(run, rows, policy);
        return Optional.of(new Claim(run.getId(), run.getPlanVersionId(), row.getItemId(), row.getId(), token,
                run.getExecutionId(), run.getSubmittedSha(), source));
    }

    /**
     * Accepts only deterministic scores; LLM scores require the private safety/ledger boundary.
     * @param claim current fencing token and exact provenance
     * @param score accepted deterministic measurement
     * @param now acceptance instant
     * @return false if teacher authority superseded the automatic run
     */
    @Transactional
    public boolean completeDeterministic(Claim claim, BigDecimal score, Instant now) {
        return completeDeterministic(claim, score, null, now);
    }

    /**
     * Accepts a deterministic score together with what the criterion found, so the student can be told.
     * @param claim current fencing token and exact provenance
     * @param score accepted deterministic measurement
     * @param evidence what the criterion found, worded for the student, or null when it found nothing
     * @param now acceptance instant
     * @return false if teacher authority superseded the automatic run
     */
    @Transactional
    public boolean completeDeterministic(Claim claim, BigDecimal score, String evidence, Instant now) {
        var run = locked(claim.runId());
        if (!automatic(run)) {
            return false;
        }
        var rows = rows(run);
        var row = claimed(run, rows, claim, now);
        requireDeterministic(run, row);
        new GradingPlanItemResult(row.getItemId(), GradingPlanItemResult.State.EVALUATED, score);
        if (score.stripTrailingZeros().scale() > SCORE_SCALE) {
            throw conflict("The accepted deterministic score exceeds storage precision");
        }
        row.evaluate(score, evidence);
        schedule(run, rows, policy(run));
        return true;
    }

    /**
     * Persists a local technical retry; never invents a score or retries an uncertain LLM POST.
     * @param claim current local work claim
     * @param due next retry instant
     * @param now current instant
     */
    @Transactional
    public void retryDeterministic(Claim claim, Instant due, Instant now) {
        var run = locked(claim.runId());
        if (automatic(run)) {
            var rows = rows(run);
            var row = claimed(run, rows, claim, now);
            requireDeterministic(run, row);
            if (due == null || !due.isAfter(now)) {
                throw conflict("A retry must have a future due time");
            }
            row.retry(due);
            schedule(run, rows, policy(run));
        }
    }

    /**
     * Records unexpected non-applicability or another review cause without zero/exclusion.
     * @param claim current work claim
     * @param reason trusted bounded reason
     * @param now current instant
     */
    @Transactional
    public void requireReview(Claim claim, ReviewReason reason, Instant now) {
        var run = locked(claim.runId());
        if (automatic(run)) {
            var rows = rows(run);
            var row = claimed(run, rows, claim, now);
            String code = Objects.requireNonNull(reason).name();
            row.review(code);
            run.requireReview(code);
            log.warn("GRADING_PLAN_ITEM_REVIEW_REQUIRED runId={} itemId={} reason={}", run.getId(), row.getItemId(), reason);
        }
    }

    /**
     * Ends one outstanding external item that can no longer produce a component, so a teacher decides
     * instead of a run that waits forever.
     *
     * <p>A failed, cancelled or expired inference is terminal by design: it is never re-dispatched and
     * never converted into a zero. The item records the stable cause and the run stops automatic
     * progression, which is the state the teacher queue reads. The call is idempotent: an item already
     * in review keeps the first cause, and an item that was accepted meanwhile is left untouched.
     * @param operation original item operation
     * @param reason bounded review cause, never a peer message
     * @return true when the run now requires review, false when it is already resolved or teacher-owned
     */
    @Transactional
    public boolean rejectLlm(UUID operation, ReviewReason reason) {
        String code = Objects.requireNonNull(reason).name();
        var run = locked(items.findRunIdentity(operation)
                .orElseThrow(() -> conflict("The original item operation is unavailable")));
        var item = rows(run).stream().filter(value -> value.getId().equals(operation)).findFirst()
                .orElseThrow(() -> conflict("The item operation does not belong to this run"));
        if (item.getState() == GradingPlanItemResult.State.REVIEW_REQUIRED
                || item.getState() == GradingPlanItemResult.State.AI_PENDING) {
            // A pending item already waits in the background: the failure of one more attempt is decided by the
            // background retry pass, never by sending the item to review from here.
            return true;
        }
        if (!automatic(run)) {
            return false;
        }
        if (item.getState() == GradingPlanItemResult.State.EVALUATED) {
            return false;
        }
        if (item.getState() != GradingPlanItemResult.State.WAITING_EXTERNAL) {
            throw conflict("Only an outstanding external item can be sent to review");
        }
        requireOwnedExternalOperation(run, item, inferences.findByIdForUpdate(operation).orElse(null));
        item.review(code);
        run.requireReview(code);
        log.warn("GRADING_PLAN_ITEM_REVIEW_REQUIRED runId={} itemId={} reason={}", run.getId(), item.getItemId(), reason);
        return true;
    }

    /**
     * Confirms that the retained ledger row, when it still exists, belongs to exactly this operation.
     * A missing row is accepted: it is one of the permanent causes this path has to close.
     * @param run original run
     * @param item outstanding item
     * @param inference retained ledger row, or null when it never existed
     */
    private static void requireOwnedExternalOperation(GradingPlanRunEntity run, GradingPlanRunItemEntity item,
            LlmGradingInferenceEntity inference) {
        if (inference != null && (!item.getId().equals(inference.getPlanOperationId())
                || !run.getId().equals(inference.getPlanRunId())
                || !run.getPlanVersionId().equals(inference.getPlanVersionId())
                || !item.getItemId().equals(inference.getPlanItemId()))) {
            throw conflict("The outstanding operation does not belong to its original item");
        }
    }

    /**
     * Parks an AI item that could not be graded in time: the run goes on without it and the grade is published
     * as provisional, while the item is sent again in the background.
     *
     * <p>Unlike {@link #rejectLlm}, the run does not go to review. The call is idempotent: an item that is already
     * pending only gets its next retry instant, and an item that was accepted meanwhile is left untouched. A run
     * that was already published keeps its state: the pending item is later resolved by a rectification.
     * @param operation original item operation
     * @param next instant of the next background retry
     * @return true when the item now waits in the background, false when it is resolved or teacher-owned
     */
    @Transactional
    public boolean awaitAi(UUID operation, Instant next) {
        var run = locked(items.findRunIdentity(operation)
                .orElseThrow(() -> conflict("The original item operation is unavailable")));
        var rows = rows(run);
        var item = rows.stream().filter(value -> value.getId().equals(operation)).findFirst()
                .orElseThrow(() -> conflict("The item operation does not belong to this run"));
        if (!acceptsLateAi(run)) {
            return false;
        }
        if (item.getState() == GradingPlanItemResult.State.EVALUATED
                || item.getState() == GradingPlanItemResult.State.CANCELLED) {
            return false;
        }
        if (item.getState() != GradingPlanItemResult.State.WAITING_EXTERNAL
                && item.getState() != GradingPlanItemResult.State.AI_PENDING
                && item.getState() != GradingPlanItemResult.State.REVIEW_REQUIRED) {
            throw conflict("Only an outstanding external item can wait for the AI in the background");
        }
        requireOwnedExternalOperation(run, item, inferences.findByIdForUpdate(operation).orElse(null));
        item.awaitAi(next);
        if (run.getState() == GradingPlanRunEntity.State.REVIEW_REQUIRED && rows.stream().noneMatch(value ->
                !value.getId().equals(operation) && value.getState() == GradingPlanItemResult.State.REVIEW_REQUIRED)) {
            run.transition(GradingPlanRunEntity.State.RUNNING, null);
        }
        if (run.getState() != GradingPlanRunEntity.State.PUBLISHED) {
            schedule(run, rows, policy(run));
        }
        log.info("GRADING_PLAN_ITEM_AI_PENDING runId={} itemId={} next={}", run.getId(), item.getItemId(), next);
        return true;
    }

    /**
     * Ends the background retries of an AI item because a teacher decides now, keeping the published grade as
     * provisional until the teacher acts. The item goes to review with the given cause and the run, when it was not
     * published yet, requires review.
     * @param operation original item operation
     * @param reason bounded review cause
     * @return true when the item is in review, false when it is resolved or teacher-owned
     */
    @Transactional
    public boolean reviewPendingAi(UUID operation, ReviewReason reason) {
        var run = locked(items.findRunIdentity(operation)
                .orElseThrow(() -> conflict("The original item operation is unavailable")));
        var item = rows(run).stream().filter(value -> value.getId().equals(operation)).findFirst()
                .orElseThrow(() -> conflict("The item operation does not belong to this run"));
        if (!acceptsLateAi(run) || item.getState() == GradingPlanItemResult.State.EVALUATED
                || item.getState() == GradingPlanItemResult.State.CANCELLED) {
            return false;
        }
        String code = Objects.requireNonNull(reason).name();
        item.review(code);
        if (run.getState() != GradingPlanRunEntity.State.PUBLISHED) {
            run.requireReview(code);
        }
        log.warn("GRADING_PLAN_ITEM_REVIEW_REQUIRED runId={} itemId={} reason={}", run.getId(), item.getItemId(), reason);
        return true;
    }

    /**
     * Makes the background step of an AI item due now, for a teacher who asks to retry the AI.
     * @param operation original item operation
     * @param at instant the step becomes due
     * @return true when the item waits or sits in review and may still be retried, false otherwise
     */
    @Transactional
    public boolean scheduleAiStep(UUID operation, Instant at) {
        var run = locked(items.findRunIdentity(operation)
                .orElseThrow(() -> conflict("The original item operation is unavailable")));
        var item = rows(run).stream().filter(value -> value.getId().equals(operation)).findFirst()
                .orElseThrow(() -> conflict("The item operation does not belong to this run"));
        if (!acceptsLateAi(run) || item.getState() != GradingPlanItemResult.State.AI_PENDING
                && item.getState() != GradingPlanItemResult.State.REVIEW_REQUIRED) {
            return false;
        }
        item.scheduleAiStep(at);
        return true;
    }

    /**
     * Stops the background retries of an AI item because a teacher graded the attempt by hand.
     * @param operation original item operation
     * @return true when the item was cancelled
     */
    @Transactional
    public boolean cancelPendingAi(UUID operation) {
        var run = locked(items.findRunIdentity(operation)
                .orElseThrow(() -> conflict("The original item operation is unavailable")));
        var item = rows(run).stream().filter(value -> value.getId().equals(operation)).findFirst()
                .orElseThrow(() -> conflict("The item operation does not belong to this run"));
        if (item.getState() != GradingPlanItemResult.State.AI_PENDING
                && item.getState() != GradingPlanItemResult.State.REVIEW_REQUIRED) {
            return false;
        }
        item.cancel();
        log.info("GRADING_PLAN_ITEM_AI_CANCELLED runId={} itemId={}", run.getId(), item.getItemId());
        return true;
    }

    /**
     * Whether the answer of an AI item may be accepted now: the run is in automatic progress, or the item is a
     * pending one whose run is waiting for it, was published as provisional or waits in review.
     * @param run locked run
     * @param item the AI item
     * @return true when its answer may be accepted
     */
    private boolean acceptsLlm(GradingPlanRunEntity run, GradingPlanRunItemEntity item) {
        return item.getState() == GradingPlanItemResult.State.AI_PENDING ? acceptsLateAi(run) : automatic(run);
    }

    /**
     * Whether a run may still take the answer of an AI item: it is in automatic progress, was published as
     * provisional, or waits in review. A run a teacher took over refuses it, and the check records that takeover.
     * @param run locked run
     * @return true when the late answer may be accepted
     */
    private boolean acceptsLateAi(GradingPlanRunEntity run) {
        boolean automatic = automatic(run);
        return !run.isRetest() && (automatic || run.getState() == GradingPlanRunEntity.State.PUBLISHED
                || run.getState() == GradingPlanRunEntity.State.REVIEW_REQUIRED
                || run.getState() == GradingPlanRunEntity.State.READY_TO_PUBLISH);
    }

    /**
     * Takes a deterministic criterion out of the calculation because the submission gives it nothing
     * to measure. It advances the tiers exactly like an evaluated item and its weight is later
     * redistributed by the calculator; it is never a score.
     * @param claim current fenced work claim
     * @param cause bounded cause reported by the deterministic adapter
     * @param now current instant
     * @return false if teacher authority superseded the automatic run
     */
    @Transactional
    public boolean markNotApplicable(Claim claim, GradingPlanDeterministicEvaluator.NotApplicable.Cause cause, Instant now) {
        var run = locked(claim.runId());
        if (!automatic(run)) {
            return false;
        }
        var rows = rows(run);
        var row = claimed(run, rows, claim, now);
        requireDeterministic(run, row);
        row.notApplicable(Objects.requireNonNull(cause).name());
        log.info("GRADING_PLAN_ITEM_NOT_APPLICABLE runId={} itemId={} reason={}", run.getId(), row.getItemId(), cause);
        schedule(run, rows, policy(run));
        return true;
    }

    /**
     * Scans durable hints, including leases whose owning worker disappeared.
     * @param now due cutoff
     * @param limit bounded page size
     * @return run identities which must still be claimed under locks
     */
    @Transactional(readOnly = true)
    public List<UUID> due(Instant now, int limit) {
        return runs.findDue(List.of(GradingPlanRunEntity.State.WAITING, GradingPlanRunEntity.State.RUNNING), now,
                PageRequest.of(0, limit));
    }

    /**
     * Reads an internal arithmetic result, not a publication or student-visible subtotal.
     * @param runId original run
     * @return final arithmetic only when every accepted item is resolved
     */
    @Transactional(readOnly = true)
    public Optional<GradingPlanCalculator.CalculatedGrade> calculated(UUID runId) {
        var run = runs.findById(runId).orElseThrow(() -> conflict("The grading run is unavailable"));
        return new GradingPlanCalculator().calculate(policy(run),
                items.findAllByRunIdOrderByItemId(runId).stream().map(GradingPlanRunItemEntity::result).toList());
    }

    /**
     * Commits the original LLM operation and item handoff atomically, only when the live gates and
     * the pinned plan authorise exactly this operation.
     * @param claim original item claim, fenced until the initial reservation
     * @param request trusted prepared original input
     * @param practicalSwitchEnabled practical switch frozen with the attempt
     * @param permission current authoritative master permission
     * @param now current instant
     * @return original inference, or empty after teacher takeover, waiting or review
     */
    @Transactional
    public Optional<UUID> reserveLlm(Claim claim, GradingInferenceRequest request, boolean practicalSwitchEnabled,
            RepositoryGradingSelectionPolicy.AiPermission permission, Instant now) {
        var run = locked(claim.runId());
        if (!automatic(run)) {
            return Optional.empty();
        }
        var rows = rows(run);
        var row = rows.stream().filter(item -> item.getId().equals(claim.operationId())).findFirst()
                .orElseThrow(() -> conflict("The item operation does not belong to this run"));
        if (!run.getPlanVersionId().equals(claim.planVersionId()) || !run.getExecutionId().equals(claim.executionId())
                || !run.getSubmittedSha().equals(claim.submittedSha()) || !row.getItemId().equals(claim.itemId())) {
            throw conflict("The LLM handoff does not match its original frozen run");
        }
        if (policy(run).items().stream().filter(item -> item.itemId().equals(row.getItemId())).findFirst().orElseThrow().source()
                != GradingPlan.Source.NON_DETERMINISTIC) {
            throw conflict("Only an original LLM item can reserve an inference");
        }
        if (row.getState() != GradingPlanItemResult.State.WAITING_EXTERNAL) {
            claimed(run, rows, claim, now);
        }
        if (!replaysOriginalOperation(claim)) {
            var admission = ADMISSION.decide(evaluatorOf(run), practicalSwitchEnabled, permission,
                    authorizedLlmOperations(run), inferences.countByPlanRunId(run.getId()));
            if (admission != PlanInferenceAdmission.Admission.READY) {
                return refuse(run, row, admission, permission);
            }
        }
        UUID identity = llmReservations.reserve(run, row, request, now);
        row.waitForExternal();
        schedule(run, rows, policy(run));
        return Optional.of(identity);
    }

    /**
     * A repeated operation is the same allocation, never a second reservation.
     * @param claim current original item claim
     * @return true when the ledger already owns this exact operation
     */
    private boolean replaysOriginalOperation(Claim claim) {
        return inferences.findById(claim.operationId()).isPresent();
    }

    /**
     * Applies the consequence of a refused reservation: waiting spends nothing, a confirmed
     * disablement or an exhausted authorisation goes to the teacher, never to a silent zero.
     * @param run locked original run
     * @param row claimed original item
     * @param admission refusal
     * @param permission reported permission, to keep the review reason exact
     * @return empty, as no operation was reserved
     */
    private Optional<UUID> refuse(GradingPlanRunEntity run, GradingPlanRunItemEntity row,
            PlanInferenceAdmission.Admission admission, RepositoryGradingSelectionPolicy.AiPermission permission) {
        switch (admission) {
            case WAIT_FOR_PERMISSION -> {
                // Nothing is spent: the claim expires and a later pass rechecks the permission.
            }
            case TEACHER_REVIEW -> review(run, row, permission == RepositoryGradingSelectionPolicy.AiPermission.DISABLED
                    ? ReviewReason.PERMISSION_DISABLED : ReviewReason.PRACTICAL_SWITCH_DISABLED);
            case BUDGET_EXHAUSTED -> review(run, row, ReviewReason.BUDGET_EXHAUSTED);
            default -> throw conflict("An internal attempt cannot reserve an original plan operation");
        }
        return Optional.empty();
    }

    private static void review(GradingPlanRunEntity run, GradingPlanRunItemEntity row, ReviewReason reason) {
        row.review(reason.name());
        run.requireReview(reason.name());
        log.warn("GRADING_PLAN_ITEM_REVIEW_REQUIRED runId={} itemId={} reason={}", run.getId(), row.getItemId(), reason);
    }

    /**
     * The pinned version is the spending authorisation: one approved LLM criterion is one operation.
     * @param run original run
     * @return LLM criteria of the frozen plan
     */
    private int authorizedLlmOperations(GradingPlanRunEntity run) {
        return (int) policy(run).items().stream().filter(item -> item.source() == GradingPlan.Source.NON_DETERMINISTIC)
                .count();
    }

    private GradingEvaluator evaluatorOf(GradingPlanRunEntity run) {
        return attempts.findByIdWithChallenge(run.getAttemptId()).map(AttemptEntity::getGradingEvaluator)
                .orElseThrow(() -> conflict("The original attempt is unavailable"));
    }

    /**
     * Rechecks authority/holds before any potentially paid independent review.
     * @param operation original item operation
     * @return retained snapshot after releasing locks, or empty after teacher takeover
     */
    @Transactional
    public Optional<LlmGradingInferenceStore.Snapshot> prepareLlmReview(UUID operation) {
        var run = locked(items.findRunIdentity(operation).orElseThrow(() -> conflict("The original item operation is unavailable")));
        if (llmResults.existsById(operation)) {
            return Optional.empty();
        }
        var item = rows(run).stream().filter(value -> value.getId().equals(operation)).findFirst().orElseThrow();
        if (!acceptsLlm(run, item)) {
            return Optional.empty();
        }
        var inference = inferences.findByIdForUpdate(operation).orElseThrow(() -> conflict("The original inference is unavailable"));
        em.refresh(inference, LockModeType.PESSIMISTIC_WRITE);
        requireAcceptableLlm(run, item, inference);
        return Optional.of(inferenceStore.find(operation));
    }

    /**
     * Accepts reviewed original LLM data and advances its persisted tier atomically.
     * @param operation original item operation
     * @param reviewed opaque positive safety preparation from outside transactions
     * @param now acceptance instant, not retention finality
     * @return accepted/replayed, or false when teacher authority won
     */
    @Transactional
    public boolean completeLlm(UUID operation, GradingFeedbackPreparationService.Prepared reviewed, Instant now) {
        var run = locked(items.findRunIdentity(operation).orElseThrow(() -> conflict("The original item operation is unavailable")));
        if (llmResults.existsById(operation)) {
            return true;
        }
        var rows = rows(run);
        var item = rows.stream().filter(value -> value.getId().equals(operation)).findFirst().orElseThrow();
        if (!acceptsLlm(run, item)) {
            return false;
        }
        var inference = inferences.findByIdForUpdate(operation).orElseThrow(() -> conflict("The original inference is unavailable"));
        em.refresh(inference, LockModeType.PESSIMISTIC_WRITE);
        requireAcceptableLlm(run, item, inference);
        var current = inferenceStore.find(operation);
        if (reviewed == null || !reviewed.matches(current) || reviewed.grade().criteria().size() != 1
                || !reviewed.grade().rubricVersionId().equals(inference.getLlmGradingVersionId())) {
            throw conflict("The review does not cover the original retained component");
        }
        var criterion = reviewed.grade().criteria().getFirst();
        if (!criterion.criterionId().equals(item.getItemId())
                || criterion.weight().compareTo(BigDecimal.valueOf(GradingPlanLimits.MAX_SCORE)) != 0) {
            throw conflict("Only the original independent criterion can contribute a component score");
        }
        int score = criterion.score().intValueExact();
        em.persist(new GradingPlanLlmResultEntity(operation, score, JSON.writeValueAsString(reviewed.content()),
                reviewed.assessment().approvedComments().size(), now));
        item.evaluate(BigDecimal.valueOf(score));
        if (run.getState() == GradingPlanRunEntity.State.PUBLISHED) {
            rectification.rectify(run, rows, operation);
            startRetention(run, inference);
        } else {
            schedule(run, rows, policy(run));
        }
        return true;
    }

    /**
     * Records the correction boundary of an inference that was accepted after the grade was published, as the
     * publication did for the others: it was left out then because its answer was still to be accepted, so its
     * retention would otherwise never start.
     * @param run published original run
     * @param inference locked ledger row of the item that was just accepted
     */
    private void startRetention(GradingPlanRunEntity run, LlmGradingInferenceEntity inference) {
        feedback.findByAttemptId(run.getAttemptId())
                .filter(published -> run.getId().equals(published.getPlanRunId()))
                .ifPresent(published -> retention.recordCorrectionBoundary(inference.getId(),
                        published.getPublishedAt(), inference.isRetentionHold()));
    }

    private static void requireAcceptableLlm(GradingPlanRunEntity run, GradingPlanRunItemEntity item,
            LlmGradingInferenceEntity inference) {
        if (item.getState() != GradingPlanItemResult.State.WAITING_EXTERNAL
                && item.getState() != GradingPlanItemResult.State.AI_PENDING
                || !item.getId().equals(inference.getPlanOperationId())
                || !run.getId().equals(inference.getPlanRunId()) || !run.getPlanVersionId().equals(inference.getPlanVersionId())
                || !item.getItemId().equals(inference.getPlanItemId()) || !run.getExecutionId().equals(inference.getExecutionId())
                || !run.getSubmittedSha().equals(inference.getSubmittedSha()) || inference.getState() != GradingInferenceState.COMPLETED
                || inference.isRetentionHold() || inference.isFeedbackDraftOpen() || inference.getPayloadErasedAt() != null
                || inference.getCorrectionFinalizedAt() != null) {
            throw conflict("The original component is no longer eligible for private acceptance");
        }
    }

    private AttemptEntity lockAttempt(String id) {
        var attempt = attempts.findByIdWithChallengeForUpdate(id).orElseThrow(() -> new AttemptNotFoundException(id));
        em.refresh(attempt);
        return attempt;
    }

    private GradingPlanRunEntity locked(UUID identity) {
        String attemptId = runs.findAttemptIdentity(identity).orElseThrow(() -> conflict("The grading run is unavailable"));
        var attempt = lockAttempt(attemptId);
        var run = runs.findLocked(identity).orElseThrow();
        em.refresh(run, LockModeType.PESSIMISTIC_WRITE);
        if (!Objects.equals(run.getSubmittedSha(), attempt.getSubmittedSha())) {
            throw conflict("The grading run no longer matches its frozen delivery");
        }
        return run;
    }

    private boolean automatic(GradingPlanRunEntity run) {
        if (teacherCorrections.existsByAttemptId(run.getAttemptId())) {
            run.transition(GradingPlanRunEntity.State.SUPERSEDED_BY_TEACHER, null);
        }
        return run.getState() == GradingPlanRunEntity.State.WAITING || run.getState() == GradingPlanRunEntity.State.RUNNING;
    }

    private List<GradingPlanRunItemEntity> rows(GradingPlanRunEntity run) {
        var result = items.findAllByRunIdOrderByItemId(run.getId());
        result.forEach(em::refresh);
        return result;
    }

    private GradingPlan policy(GradingPlanRunEntity run) {
        var version = versions.findById(run.getPlanVersionId()).orElseThrow(() -> conflict("The original plan is unavailable"));
        return JSON.readValue(version.getDocumentContent(), GradingPlanDocument.class).policy();
    }

    private GradingPlanRunItemEntity claimed(GradingPlanRunEntity run, List<GradingPlanRunItemEntity> rows,
                                            Claim claim, Instant now) {
        var row = rows.stream().filter(item -> item.getId().equals(claim.operationId())).findFirst()
                .orElseThrow(() -> conflict("The work operation does not belong to this run"));
        if (!run.getPlanVersionId().equals(claim.planVersionId()) || !run.getExecutionId().equals(claim.executionId())
                || !run.getSubmittedSha().equals(claim.submittedSha()) || !row.getItemId().equals(claim.itemId())
                || row.getState() != GradingPlanItemResult.State.RUNNING || !Objects.equals(row.getClaimToken(), claim.token())
                || row.getClaimedUntil() == null || !row.getClaimedUntil().isAfter(now)) {
            throw conflict("The work claim is stale or does not match the frozen run");
        }
        return row;
    }

    private void requireDeterministic(GradingPlanRunEntity run, GradingPlanRunItemEntity row) {
        var source = policy(run).items().stream().filter(item -> item.itemId().equals(row.getItemId()))
                .findFirst().orElseThrow().source();
        if (source != GradingPlan.Source.DETERMINISTIC) {
            throw conflict("LLM results require independent safety and original ledger acceptance");
        }
    }

    private void schedule(GradingPlanRunEntity run, List<GradingPlanRunItemEntity> rows, GradingPlan policy) {
        var tier = policy.nextTier(rows.stream().map(GradingPlanRunItemEntity::result).toList());
        boolean pendingAi = rows.stream().anyMatch(row -> row.getState() == GradingPlanItemResult.State.AI_PENDING);
        if (tier.isEmpty() && pendingAi
                && rows.stream().noneMatch(row -> row.getState() == GradingPlanItemResult.State.EVALUATED)) {
            // Nothing but pending AI criteria is left, so there is no grade to publish, not even a provisional one:
            // the background retries drive the item and nothing else needs to scan this run.
            run.transition(GradingPlanRunEntity.State.RUNNING, null);
        } else if (tier.isEmpty() && rows.stream().noneMatch(row -> row.getState() == GradingPlanItemResult.State.EVALUATED)) {
            // Every criterion resolved as not applicable: there is no global grade to publish, so a
            // teacher decides instead of leaving a run that claims it is ready but can never publish.
            run.requireReview(ReviewReason.ALL_NOT_APPLICABLE.name());
            log.warn("GRADING_PLAN_RUN_REVIEW_REQUIRED runId={} reason={}", run.getId(), ReviewReason.ALL_NOT_APPLICABLE);
        } else if (tier.isEmpty()) {
            run.transition(GradingPlanRunEntity.State.READY_TO_PUBLISH, null);
        } else {
            var ids = tier.stream().map(GradingPlan.Item::itemId).toList();
            var due = rows.stream().filter(row -> ids.contains(row.getItemId())).map(GradingPlanRunItemEntity::getNextActionAt)
                    .filter(Objects::nonNull).min(Comparator.naturalOrder()).orElse(null);
            run.transition(GradingPlanRunEntity.State.RUNNING, due);
        }
    }

    private static boolean eligible(GradingPlanRunItemEntity row, Instant now) {
        return row.getNextActionAt() != null && !row.getNextActionAt().isAfter(now)
                && row.getState() != GradingPlanItemResult.State.EVALUATED
                && row.getState() != GradingPlanItemResult.State.NOT_APPLICABLE
                && row.getState() != GradingPlanItemResult.State.REVIEW_REQUIRED
                && row.getState() != GradingPlanItemResult.State.WAITING_EXTERNAL
                && row.getState() != GradingPlanItemResult.State.AI_PENDING
                && row.getState() != GradingPlanItemResult.State.CANCELLED;
    }

    private static GradingPlanConflictException conflict(String message) {
        return new GradingPlanConflictException(message);
    }

    /**
     * Internal work identity; no HTTP model-result ingestion accepts this record.
     * @param runId original run
     * @param planVersionId exact original policy
     * @param itemId original criterion
     * @param operationId stable work identity
     * @param token current lease fencing token
     * @param executionId exact execution
     * @param submittedSha exact frozen delivery
     * @param source original score owner
     */
    public record Claim(UUID runId, UUID planVersionId, String itemId, UUID operationId, UUID token,
                        UUID executionId, String submittedSha, GradingPlan.Source source) { }

    /**
     * What is known of one criterion when a retest run starts.
     * @param itemId the criterion of the plan
     * @param state EVALUATED, NOT_APPLICABLE, or WAITING_TIER for a criterion that is scored again
     * @param score the accepted score, only for EVALUATED
     */
    public record RetestSeed(String itemId, GradingPlanItemResult.State state, BigDecimal score) { }

    /**
     * How far a retest run got.
     * @param state the run state
     * @param grade the grade its criteria compute, present only once every criterion is resolved
     */
    public record RetestProgress(GradingPlanRunEntity.State state, Optional<BigDecimal> grade) { }

    /** Safe review codes, not arbitrary exception messages. */
    public enum ReviewReason {
        /** Required measurement unexpectedly does not apply. */
        UNEXPECTED_NOT_APPLICABLE,
        /** The check declares no support for the plan language, a configuration error. */
        LANGUAGE_NOT_APPLICABLE,
        /** Required adapter is unavailable. */
        ADAPTER_UNAVAILABLE,
        /** The original plan document or its attempt cannot be read. */
        PLAN_UNAVAILABLE,
        /** The frozen delivery sources cannot be read. */
        SOURCES_UNAVAILABLE,
        /** The retained sandbox evidence cannot be reproduced. */
        EVIDENCE_UNAVAILABLE,
        /** The student delivery does not compile, which no criterion can measure. */
        NO_COMPILE,
        /** The check only produced an advisory result that a teacher has to confirm. */
        TEACHER_CONFIRMATION_REQUIRED,
        /** Every criterion had nothing to measure, so there is no grade to publish. */
        ALL_NOT_APPLICABLE,
        /** No set of weights can make the consumer reproduce the published grade. */
        GRADE_NOT_REPRESENTABLE,
        /** Live permission cannot be established. */
        PERMISSION_UNAVAILABLE,
        /** The course's master permission is confirmed disabled. */
        PERMISSION_DISABLED,
        /** The practical switch of the attempt is confirmed off. */
        PRACTICAL_SWITCH_DISABLED,
        /** The pinned plan has no authorised operation left to reserve. */
        BUDGET_EXHAUSTED,
        /** Automatic technical recovery has been exhausted. */
        TECHNICAL_FAILURE,
        /** The provider answered that the operation failed, which no retry this service owns can repair. */
        INFERENCE_FAILED,
        /** The operation disappeared or was cancelled before producing a component. */
        INFERENCE_UNAVAILABLE,
        /** The operation never reached a terminal state inside the maximum external window. */
        INFERENCE_TIMEOUT,
        /** The independent safety review definitively refused the retained output, so no retry can publish it. */
        PUBLICATION_SAFETY_REJECTED,
        /**
         * The grading request is larger than the documented maximum: refused before sending, or answered by the peer
         * with an explicit too-large failure. Sending the same bytes again cannot succeed.
         */
        REQUEST_TOO_LARGE,
        /** No AI was available for the function (no teacher key, function off) and the hold ended: a teacher grades it. */
        AI_UNAVAILABLE;

        /** Failure reason the peer reports when a held operation ran out of time without an AI to run it. */
        public static final String AI_UNAVAILABLE_MANUAL = "AI_UNAVAILABLE_MANUAL";

        /**
         * Review cause of a plan inference that ended rejected and will not be retried.
         * @param outcomeCode bounded outcome code stored on the ledger row, possibly null
         * @return {@link #REQUEST_TOO_LARGE} for a too-large rejection, {@link #AI_UNAVAILABLE} when no AI was
         *         available, {@link #INFERENCE_TIMEOUT} for an unknown outcome, {@link #INFERENCE_UNAVAILABLE} for a
         *         failed review or an unavailable AI, {@link #PUBLICATION_SAFETY_REJECTED} for rejected feedback,
         *         {@link #BUDGET_EXHAUSTED} for an exhausted budget, otherwise {@link #INFERENCE_FAILED}
         */
        public static ReviewReason ofRejectedInference(String outcomeCode) {
            if (outcomeCode == null) {
                return INFERENCE_FAILED;
            }
            return switch (outcomeCode) {
                case AI_UNAVAILABLE_MANUAL -> AI_UNAVAILABLE;
                case "REQUEST_TOO_LARGE" -> REQUEST_TOO_LARGE;
                case "OUTCOME_UNKNOWN" -> INFERENCE_TIMEOUT;
                case "REVIEW_FAILED", "AI_UNAVAILABLE" -> INFERENCE_UNAVAILABLE;
                case "FEEDBACK_REJECTED" -> PUBLICATION_SAFETY_REJECTED;
                case "BUDGET_EXHAUSTED" -> BUDGET_EXHAUSTED;
                default -> INFERENCE_FAILED;
            };
        }
    }
}

