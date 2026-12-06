package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelection;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferencePort;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingCodeCommentValidator;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceResponseValidator;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceSnapshotCodec;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryAction;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPromptRenderer;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPromptRenderer.RenderedPrompt;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingSchemaRepair;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingInferenceEntity;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionType;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ExecutionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Durable local inference ledger. Every write is committed independently; no provider call occurs under its locks. */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.PreserveStackTrace", "PMD.GodClass"})
public class LlmGradingInferenceStore {

    /** Complete immutable input codec. */
    private static final GradingInferenceSnapshotCodec CODEC = new GradingInferenceSnapshotCodec();
    /** Implemented historical prompt renderer, used only for a fresh reservation. */
    private static final GradingPromptRenderer RENDERER = new GradingPromptRenderer();
    /** Correlation and arithmetic checks, not feedback approval. */
    private static final GradingInferenceResponseValidator VALIDATOR = new GradingInferenceResponseValidator();
    /** Optional comment validation never changes a valid criterion score or promotes text to publication approval. */
    private static final GradingCodeCommentValidator COMMENTS = new GradingCodeCommentValidator();
    /** Initial reservations serialize on their owned attempt. */
    private final AttemptJpaRepository attempts;
    /** Completed SUBMIT execution ownership. */
    private final ExecutionJpaRepository executions;
    /** Original stored rubric content, never current authoring selection. */
    private final LlmGradingVersionService versions;
    /** Durable requests and fenced outcomes. */
    private final LlmGradingInferenceJpaRepository inferences;
    /** Teacher corrections stop new spending, not only academic publication. */
    private final ar.edu.utn.frc.tup.p4.repositories.TeacherCorrectionJpaRepository teacherCorrections;
    /** Shared time source, independent of provider latency. */
    private final Clock clock;
    /** Approved delays of the durable recovery schedule. */
    private final ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryProperties properties;
    /** A plan pin must never allocate through exclusive legacy ownership. */
    private final ar.edu.utn.frc.tup.p4.repositories.GradingPlanAttemptPinJpaRepository planPins;
    /** Optional bounded counters, absent in contexts that do not expose a metrics catalog. */
    private final org.springframework.beans.factory.ObjectProvider<
            ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingAiMetrics> metrics;

    /**
     * Reserves one initial inference per attempt without dispatching it or inventing a regeneration budget.
     * Exact same-ID replay reads original rendered bytes even after deployment changes.
     * @param request prepared input from trusted loaders
     * @return committed private snapshot
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Snapshot reserve(GradingInferenceRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("A prepared grading inference request is required");
        }
        var attempt = attempts.findByIdWithChallengeForUpdate(request.selection().attemptId())
                .orElseThrow(() -> new AttemptNotFoundException(request.selection().attemptId()));
        if (planPins.existsById(attempt.getId())) {
            throw new IllegalStateException("Plan attempts require independent item-owned inference reservation");
        }
        var existing = inferences.findById(request.inferenceId());
        if (existing.isPresent()) {
            var retained = existing.orElseThrow();
            if (!retained.getPayloadHash().equals(request.payloadHash())) {
                throw new IllegalStateException("An inference identity cannot be reused with different input");
            }
            return snapshot(retained);
        }
        if (inferences.existsByAttemptId(attempt.getId())) {
            throw new IllegalStateException("Explicit bounded regeneration is required before allocating another inference");
        }
        if (!request.selection().challengeId().equals(attempt.getPracticalChallenge().getId())
                || !request.selection().rubric().versionId().equals(attempt.getLlmGradingVersionId())
                || !request.submission().submittedSha().equals(attempt.getSubmittedSha())
                || attempt.getSubmissionDatetime() == null
                || !request.submission().courseCohortId().equals(attempt.getCourseCohortId())) {
            throw new IllegalArgumentException("Inference input does not match the original submitted attempt");
        }
        var rubric = versions.find(attempt.getLlmGradingVersionId());
        var canonical = new GradingInferenceRequest(request.inferenceId(), new RepositoryGradingSelection(attempt.getId(),
                attempt.getPracticalChallenge().getId(), RepositoryGradingSelection.Mode.LLM, rubric),
                request.submission(), request.execution(), request.refactoringEvidence(),
                request.feedbackLanguage());
        if (!canonical.payloadHash().equals(request.payloadHash())) {
            throw new IllegalArgumentException("Inference rubric content differs from its original version");
        }
        var candidates = executions.findAllBySandboxExecutionIdOrderByCreationDatetimeAsc(
                request.execution().sandboxExecutionId());
        // A run id can own several executions: bind the newest finished one of this attempt, else its oldest.
        var execution = EffectiveExecution.choose(candidates, attempt.getId())
                .orElseThrow(() -> new IllegalArgumentException("The bound sandbox execution is unavailable"));
        if (!execution.getAttempt().getId().equals(attempt.getId()) || execution.getType() != ExecutionType.SUBMIT
                || execution.getStatus() != ExecutionStatus.DONE) {
            throw new IllegalArgumentException("Inference requires a completed submission execution owned by the attempt");
        }
        var row = new LlmGradingInferenceEntity(request, execution.getId(), CODEC.encode(request),
                RENDERER.render(request), clock.instant());
        row.scheduleRecovery(GradingRecoveryAction.RETRY_DISPATCH, clock.instant());
        return snapshot(inferences.saveAndFlush(row));
    }

    /**
     * Retains the exact envelope before the first network call; retries never rebuild it.
     * @param id retained inference identity
     * @param body exact request bytes
     * @param sha256 hash of the request bytes
     * @return the retained request body
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public String retainWireRequest(UUID id, String body, String sha256) {
        var row = locked(id);
        if (row.getWireRequestBody() == null) {
            if (!ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingWireRequest.sha256(body).equals(sha256)) {
                throw new IllegalArgumentException("The retained wire hash must match the exact request bytes");
            }
            row.recordWireRequest(1, body, sha256);
        }
        return row.getWireRequestBody();
    }

    /**
     * Reads the envelope retained before dispatch, including after process recovery.
     * @param id retained inference identity
     * @return the retained request body, or null when none was recorded
     */
    @Transactional(readOnly = true)
    public String wireRequest(UUID id) {
        return inferences.findById(id).orElseThrow().getWireRequestBody();
    }

    /**
     * Reads the call number of an inference, which decides the identity its wire request travels under.
     * @param id retained inference identity
     * @return attempt number, starting at 1
     */
    @Transactional(readOnly = true)
    public int attemptNo(UUID id) {
        return inferences.findById(id).orElseThrow().getAttemptNo();
    }

    /**
     * Commits one exclusive dispatch claim. Callers must independently check current permission and teacher authority.
     * Unknown, active, rejected, completed and cancelled work is never automatically reclaimed.
     * @param id retained inference identity
     * @return fenced original input, or empty when no new dispatch is permitted
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<DispatchClaim> claim(UUID id) {
        return claim(id, Route.LEGACY_ATTEMPT);
    }

    /**
     * Commits one exclusive dispatch claim of a plan-owned component operation.
     *
     * <p>It is the same fence as {@link #claim(UUID)} and it exists so the component route and the
     * legacy attempt route can never claim each other's work: a plan operation has no legacy
     * academic publication, and a legacy inference has no plan item to advance.
     * @param id original item operation identity
     * @return fenced original input, or empty when no new dispatch is permitted
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<DispatchClaim> claimPlanComponent(UUID id) {
        return claim(id, Route.PLAN_COMPONENT);
    }

    private Optional<DispatchClaim> claim(UUID id, Route route) {
        String attemptId = inferences.findAttemptId(id).orElseThrow();
        attempts.findByIdWithChallengeForUpdate(attemptId).orElseThrow();
        var row = locked(id);
        boolean planOwned = row.getPlanOperationId() != null;
        if (planOwned != (route == Route.PLAN_COMPONENT)) {
            throw new IllegalStateException(planOwned
                    ? "Plan inference dispatch requires the independent component routing boundary"
                    : "The component route cannot claim an inference that no plan owns");
        }
        if (teacherCorrections.existsByAttemptId(attemptId)) {
            row.cancel(clock.instant());
            return Optional.empty();
        }
        return row.claim(clock.instant()) ? Optional.of(new DispatchClaim(row.getDispatchToken(), snapshot(row))) : Optional.empty();
    }

    /**
     * Records the outcome after dispatch, without converting uncertain or malformed outcomes to student grades.
     * Correlated invalid output is rejected without retaining raw rejected text.
     * @param id original inference identity
     * @param token committed dispatch fence
     * @param outcome adapter outcome, with null conservatively treated as unknown
     * @return retained private state, never a publishable correction
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Snapshot record(UUID id, UUID token, GradingInferencePort.Outcome outcome) {
        var row = locked(id);
        row.requirePayload();
        GradingInferenceState state = GradingInferenceState.UNKNOWN;
        String body = null;
        String code = null;
        String note = null;
        if (outcome instanceof GradingInferencePort.Completed completed) {
            try {
                var request = input(row);
                VALIDATOR.validate(request, completed);
                state = GradingInferenceState.COMPLETED;
                body = CODEC.encodeOutcome(COMMENTS.filter(request, completed));
                recordCredential(row, completed);
            } catch (IllegalArgumentException invalidOutput) {
                state = GradingInferenceState.REJECTED;
                code = "INVALID_RESPONSE";
            }
        } else if (outcome instanceof GradingInferencePort.NotDispatched) {
            state = GradingInferenceState.NOT_DISPATCHED;
        } else if (outcome instanceof GradingInferencePort.Failed failed) {
            state = GradingInferenceState.REJECTED;
            code = failed.reason();
            note = GradingSchemaRepair.note(failed.schemaErrors());
        }
        Instant now = clock.instant();
        row.finish(token, state, body, code, now);
        if (state == GradingInferenceState.COMPLETED || state == GradingInferenceState.REJECTED) {
            // The attempt is closed: its note was consumed, so only this outcome's violations may remain.
            row.recordRepairNote(note);
        }
        recordAiWait(row, state, outcome);
        scheduleAfterOutcome(row, state, now);
        return snapshot(row);
    }

    /**
     * Records the credential of a completed attempt on the ledger row and counts a real fallback to the
     * organization key once, here, because this is the single place where a receipt's credential is stored.
     * @param row locked ledger row of the attempt
     * @param completed validated outcome
     */
    private void recordCredential(LlmGradingInferenceEntity row, GradingInferencePort.Completed completed) {
        var credential = completed.credential();
        if (credential != null) {
            row.recordCredential(credential.scope(), credential.fallbackReason());
            row.recordModel(credential.modelId());
            if (ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingAiMetrics.isRealFallback(
                    credential.fallbackReason())) {
                metrics.ifAvailable(counters -> counters.teacherKeyFallback(credential.fallbackReason()));
            }
        }
    }

    /**
     * Gives up on an uncertain plan attempt so the retry service can send it again under a new identity.
     * @param id original item operation identity
     * @param now abandonment time
     * @return retained private state, now rejected with the unknown-outcome code
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Snapshot abandonUncertain(UUID id, Instant now) {
        var row = locked(id);
        row.abandonUncertain(now);
        return snapshot(row);
    }

    /**
     * Applies a correlated receipt recovered by reconciliation, without a dispatch token.
     *
     * <p>Only an operation that may still be in flight can be reconciled; a terminal row is
     * returned unchanged so a late answer never rewrites a finished outcome.
     * @param id retained inference identity
     * @param outcome recovered outcome
     * @return retained private state
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Snapshot recordReconciled(UUID id, GradingInferencePort.Outcome outcome) {
        var row = locked(id);
        if (row.getState() != GradingInferenceState.UNKNOWN
                && row.getState() != GradingInferenceState.DISPATCHING) {
            return snapshot(row);
        }
        row.requirePayload();
        GradingInferenceState state = GradingInferenceState.UNKNOWN;
        String body = null;
        String code = null;
        String note = null;
        if (outcome instanceof GradingInferencePort.Completed completed) {
            try {
                var request = input(row);
                VALIDATOR.validate(request, completed);
                state = GradingInferenceState.COMPLETED;
                body = CODEC.encodeOutcome(COMMENTS.filter(request, completed));
                recordCredential(row, completed);
            } catch (IllegalArgumentException invalidOutput) {
                state = GradingInferenceState.REJECTED;
                code = "INVALID_RESPONSE";
            }
        } else if (outcome instanceof GradingInferencePort.Failed failed) {
            state = GradingInferenceState.REJECTED;
            code = failed.reason();
            note = GradingSchemaRepair.note(failed.schemaErrors());
        }
        Instant now = clock.instant();
        row.finish(row.getDispatchToken(), state, body, code, now);
        if (state == GradingInferenceState.COMPLETED || state == GradingInferenceState.REJECTED) {
            // The attempt is closed: its note was consumed, so only this outcome's violations may remain.
            row.recordRepairNote(note);
        }
        recordAiWait(row, state, outcome);
        scheduleAfterOutcome(row, state, now);
        return snapshot(row);
    }

    /**
     * Keeps the policy wait of an operation the peer still holds, and clears it once the outcome is anything else.
     * @param row locked inference row
     * @param state recorded state
     * @param outcome what the peer answered
     */
    private static void recordAiWait(LlmGradingInferenceEntity row, GradingInferenceState state,
            GradingInferencePort.Outcome outcome) {
        if (state == GradingInferenceState.UNKNOWN && outcome instanceof GradingInferencePort.Unknown unknown) {
            row.recordAiWait(unknown.waitingReason(), unknown.aiHoldUntil());
        } else if (state != GradingInferenceState.UNKNOWN) {
            row.recordAiWait(null, null);
        }
    }

    /**
     * Schedules the next bounded action so recovery never depends on an in-memory retry.
     * A completed or rejected result needs no automatic follow-up.
     * @param row locked inference row
     * @param state recorded state
     * @param now recording instant
     */
    private void scheduleAfterOutcome(LlmGradingInferenceEntity row, GradingInferenceState state, Instant now) {
        if (state == GradingInferenceState.NOT_DISPATCHED) {
            row.scheduleRecovery(GradingRecoveryAction.RETRY_DISPATCH, now.plus(properties.retryDelay()));
        } else if (state == GradingInferenceState.UNKNOWN) {
            row.scheduleRecovery(GradingRecoveryAction.RECONCILE, now.plus(properties.reconcileDelay()));
        }
    }

    /**
     * Stops future claims while retaining input and any late receipt for audit; does not publish a correction.
     * @param id inference to stop
     * @return retained cancellation
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Snapshot cancel(UUID id) {
        var row = locked(id);
        row.cancel(clock.instant());
        row.clearRecovery();
        return snapshot(row);
    }

    /**
     * Conservatively recovers a claim abandoned before an orchestration-supplied cutoff.
     * No lease duration is invented here, and no uncertain request becomes retryable.
     * The original fence remains valid for a late correlated receipt.
     * @param id original inference identity
     * @param claimedBefore explicit cutoff established by the caller's dispatch/reconciliation policy
     * @return retained state, unchanged if not an old active claim
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Snapshot recoverInterruptedDispatch(UUID id, Instant claimedBefore) {
        if (claimedBefore == null) {
            throw new IllegalArgumentException("An explicit dispatch recovery cutoff is required");
        }
        var row = locked(id);
        if (row.getState() == GradingInferenceState.DISPATCHING && row.getUpdatedAt().isBefore(claimedBefore)) {
            Instant now = clock.instant();
            row.finish(row.getDispatchToken(), GradingInferenceState.UNKNOWN, null, null, now);
            row.scheduleRecovery(GradingRecoveryAction.RECONCILE, now.plus(properties.reconcileDelay()));
        }
        return snapshot(row);
    }

    /**
     * Internal private read, for authorized orchestration only.
     * @param id retained inference
     * @return complete original input, prompt and outcome
     */
    @Transactional(readOnly = true)
    public Snapshot find(UUID id) {
        return snapshot(inferences.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("The inference reservation is unavailable")));
    }

    /**
     * Resolves the immutable owner before choosing an academic or private result route.
     * @param id original inference identity
     * @return true only for a plan-owned item operation
     */
    @Transactional(readOnly = true)
    public boolean isPlanOperation(UUID id) {
        return inferences.existsByIdAndPlanOperationId(id, id);
    }

    private LlmGradingInferenceEntity locked(UUID id) {
        return inferences.findByIdForUpdate(id)
                .orElseThrow(() -> new IllegalArgumentException("The inference reservation is unavailable"));
    }

    private static GradingInferenceRequest input(LlmGradingInferenceEntity row) {
        var input = CODEC.decode(row.getInputSnapshot());
        if (!input.inferenceId().equals(row.getId()) || !input.payloadHash().equals(row.getPayloadHash())) {
            throw new IllegalStateException("The retained inference input failed its identity check");
        }
        return input;
    }

    private static Snapshot snapshot(LlmGradingInferenceEntity row) {
        row.requirePayload();
        var request = input(row);
        var prompt = new RenderedPrompt(row.getId(), row.getPayloadHash(), row.getPromptTemplateVersion(), row.getSystemInstructions(),
                row.getPromptInputJson(), row.getOutputSchemaJson());
        var completed = row.getOutcomeSnapshot() == null ? null : CODEC.decodeOutcome(row.getOutcomeSnapshot());
        if (completed != null) {
            try {
                VALIDATOR.validate(request, completed);
                if (!COMMENTS.filter(request, completed).equals(completed)) {
                    throw new IllegalArgumentException("The retained comment anchors are invalid");
                }
            } catch (IllegalArgumentException invalidReceipt) {
                throw new IllegalStateException("The retained inference outcome failed its identity or arithmetic check");
            }
        }
        return new Snapshot(row.getId(), row.getState(), row.getDispatchCount(),
                row.currentAttemptStartedAt(), row.getUpdatedAt(), request, prompt,
                completed, row.getOutcomeCode(), row.getRepairNote(), row.getAttemptNo());
    }

    /**
     * Private immutable ledger view, not an HTTP response or a publication approval.
     * @param inferenceId original identity
     * @param state durable operational state
     * @param dispatchCount committed claim count, not a money ledger
     * @param attemptStartedAt start of the current attempt: the original reservation until a retry restarts it
     * @param updatedAt last state transition
     * @param request original input
     * @param prompt exact retained prompt parts
     * @param completed correlated private outcome, if retained
     * @param outcomeCode safe diagnostic, if rejected
     * @param repairNote sanitized schema violations to send with the next attempt, if any
     * @param attemptNo number of the call this state belongs to, starting at 1
     */
    public record Snapshot(UUID inferenceId, GradingInferenceState state, int dispatchCount, Instant attemptStartedAt, Instant updatedAt,
                           GradingInferenceRequest request, RenderedPrompt prompt,
                           GradingInferencePort.Completed completed, String outcomeCode, String repairNote,
                           int attemptNo) {
        @Override
        public String toString() {
            return "InferenceSnapshot[inferenceId=" + inferenceId + ", state=" + state + "]";
        }
    }

    /**
     * Fenced, committed dispatch ownership; does not itself grant course permission or a spending budget.
     * @param token fence that callbacks must present
     * @param snapshot exact retained input and prompt
     */
    public record DispatchClaim(UUID token, Snapshot snapshot) {
    }

    /** Who owns the inference being claimed; the two routes never cross. */
    private enum Route {
        /** An attempt-wide legacy inference, published as an academic correction. */
        LEGACY_ATTEMPT,
        /** One original criterion of a pinned plan, accepted as a private component. */
        PLAN_COMPONENT
    }
}
