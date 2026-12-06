package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryAction;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPromptRenderer.RenderedPrompt;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanLimits;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Private immutable dispatch input and fenced mutable outcome; never serialized to students. */
@Entity
@Table(name = "llm_grading_inferences")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings({"PMD.CommentSize", "PMD.NullAssignment", "PMD.CognitiveComplexity"})
public class LlmGradingInferenceEntity implements Persistable<UUID> {

    /** Column type of an unbounded private text body. */
    private static final String TEXT_COLUMN = "text";

    /** Fixed length of the UUID identifiers of this domain. */
    private static final int ID_LENGTH = 36;
    /** Fixed length of a Git commit sha. */
    private static final int SHA_LENGTH = 40;
    /** Length of an externally supplied identifier. */
    private static final int EXTERNAL_ID_LENGTH = 128;
    /** Length of a lowercase SHA-256 fingerprint. */
    private static final int HASH_LENGTH = 64;
    /** Length of a bounded state or action token. */
    private static final int TOKEN_LENGTH = 24;
    /** Length of a policy wait cause. */
    private static final int WAIT_REASON_LENGTH = 40;
    /** Length of a short outcome or error code. */
    private static final int CODE_LENGTH = 32;
    /** Length of a credential scope token. */
    private static final int CREDENTIAL_SCOPE_LENGTH = 16;
    /** Length of the retained model identity. */
    private static final int MODEL_ID_LENGTH = 128;

    /** Assigned UUIDs must use INSERT, never merge a concurrent reservation into an existing identity. */
    @Transient
    @Getter(AccessLevel.NONE)
    private boolean newEntity = true;

    /** Stable externally allocated inference identity. */
    @Id
    @Column(name = "inference_id", updatable = false)
    private UUID id;
    /** Original owning attempt. */
    @Column(name = "attempt_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String attemptId;
    /** Original owning challenge. */
    @Column(name = "practical_challenge_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String practicalChallengeId;
    /** Exact pinned content version. */
    @Column(name = "llm_grading_version_id", nullable = false, updatable = false)
    private UUID llmGradingVersionId;
    /** Owned final-submission execution, not a student test run. */
    @Column(name = "execution_id", nullable = false, updatable = false)
    private UUID executionId;
    /** Original plan run, absent for every legacy inference. */
    @Column(name = "plan_run_id", updatable = false)
    private UUID planRunId;
    /** Original canonical plan, not the mutable challenge selection. */
    @Column(name = "plan_version_id", updatable = false)
    private UUID planVersionId;
    /** Independent logical LLM criterion. */
    @Column(name = "plan_item_id", updatable = false, length = GradingPlanLimits.ITEM_ID_LENGTH)
    private String planItemId;
    /** Stable coordinator operation; equal to the inference identity. */
    @Column(name = "plan_operation_id", updatable = false, unique = true)
    private UUID planOperationId;
    /** Initial generation only; explicit bounded regeneration is a separate future operation. */
    @Column(nullable = false, updatable = false)
    private int generation;
    /** Frozen submitted commit. */
    @Column(name = "submitted_sha", nullable = false, updatable = false, length = SHA_LENGTH)
    private String submittedSha;
    /** Bound sandbox execution identity. */
    @Column(name = "sandbox_execution_id", nullable = false, updatable = false, length = EXTERNAL_ID_LENGTH)
    private String sandboxExecutionId;
    /** Versioned input fingerprint, not a peer signature. */
    @Column(name = "payload_hash", nullable = false, updatable = false, length = HASH_LENGTH)
    private String payloadHash;
    /** Complete private input including rubric, exact sources and execution aggregates. */
    @Column(name = "input_snapshot", updatable = false, columnDefinition = TEXT_COLUMN)
    private String inputSnapshot;
    /** Exact platform template identity. */
    @Column(name = "prompt_template_version", nullable = false, updatable = false, length = EXTERNAL_ID_LENGTH)
    private String promptTemplateVersion;
    /** Exact rendered system policy, retained rather than re-rendered on retry. */
    @Column(name = "system_instructions", updatable = false, columnDefinition = TEXT_COLUMN)
    private String systemInstructions;
    /** Exact rendered private input text. */
    @Column(name = "prompt_input_json", updatable = false, columnDefinition = TEXT_COLUMN)
    private String promptInputJson;
    /** Exact rendered local response schema. */
    @Column(name = "output_schema_json", updatable = false, columnDefinition = TEXT_COLUMN)
    private String outputSchemaJson;
    /** Operational outcome, not correction publication. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = TOKEN_LENGTH)
    private GradingInferenceState state;
    /** Fences late callbacks after a known non-dispatch was claimed again. */
    @Column(name = "dispatch_token")
    private UUID dispatchToken;
    /** Counts committed dispatch claims, not measured model calls or money spent. */
    @Column(name = "dispatch_count", nullable = false)
    private int dispatchCount;
    /** Call number of a plan inference, starting at 1; a retried attempt is sent under a new wire identity. */
    @Column(name = "attempt_no", nullable = false)
    private int attemptNo = 1;
    /** Correlated output retained privately even when cancellation wins publication authority. */
    @Column(name = "outcome_snapshot", columnDefinition = TEXT_COLUMN)
    private String outcomeSnapshot;
    /** Safe diagnostic only, never raw rejected model text. */
    @Column(name = "outcome_code", length = CODE_LENGTH)
    private String outcomeCode;
    /** Sanitized schema violations of the last rejected answer, sent as a repair instruction with the next attempt. */
    @Column(name = "repair_note", columnDefinition = TEXT_COLUMN)
    private String repairNote;
    /** Start of the current attempt, null for the first one; a retry restarts the external-operation window. */
    @Column(name = "attempt_started_at")
    private Instant attemptStartedAt;
    /** Initial reservation time. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    /** Most recent committed state change. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Explicit final correction boundary, never inferred from a model response. */
    @Column(name = "correction_finalized_at")
    private Instant correctionFinalizedAt;
    /** Blocks erasure during review or appeal; lifecycle integration must maintain this under the same row lock. */
    @Column(name = "retention_hold", nullable = false)
    private boolean retentionHold;
    /** Independent of other review/appeal holds; true while any teacher feedback draft exists. */
    @Column(name = "feedback_draft_open", nullable = false)
    private boolean feedbackDraftOpen;
    /** Tombstone preserved after the dedicated payload-only erasure operation. */
    @Column(name = "payload_erased_at", updatable = false)
    private Instant payloadErasedAt;

    /** Durable next action; null means nothing is scheduled. */
    @Enumerated(EnumType.STRING)
    @Column(name = "recovery_action", length = TOKEN_LENGTH)
    private GradingRecoveryAction recoveryAction;

    /** When the scheduled action becomes eligible. */
    @Column(name = "recovery_action_at")
    private Instant recoveryActionAt;

    /** Set once when the teacher was told the attempt still has no correction. */
    @Column(name = "teacher_notified_at")
    private Instant teacherNotifiedAt;

    /** Transport contract version actually used, retained for replay of the same bytes. */
    @Column(name = "wire_contract_version")
    private Integer wireContractVersion;

    /** Exact HTTP entity-body bytes, never reconstructed from a fingerprint. */
    @Column(name = "wire_request_body", columnDefinition = TEXT_COLUMN)
    private String wireRequestBody;

    /** SHA-256 of the retained entity-body bytes used for idempotency comparison. */
    @Column(name = "wire_request_sha256", length = HASH_LENGTH)
    private String wireRequestSha256;

    /** Policy cause for which the peer holds the operation in WAITING; null when it is not held by policy. */
    @Column(name = "ai_wait_reason", length = WAIT_REASON_LENGTH)
    private String aiWaitReason;

    /** Limit of that policy wait: past it the operation is no longer expected to start. */
    @Column(name = "ai_hold_until")
    private Instant aiHoldUntil;

    /** Fenced ownership of the current recovery attempt. */
    @Column(name = "recovery_claim_token")
    private UUID recoveryClaimToken;

    /** Instant after which another worker may reclaim the action. */
    @Column(name = "recovery_claimed_until")
    private Instant recoveryClaimedUntil;

    /** Which credential graded this inference, such as the teacher's own key or the organization's; null when unreported. */
    @Column(name = "credential_scope", length = CREDENTIAL_SCOPE_LENGTH)
    private String credentialScope;

    /** Model that answered, as the receipt reported it; null when unreported. */
    @Column(name = "model_id", length = MODEL_ID_LENGTH)
    private String modelId;

    /** Why the teacher's key was not the one used, when the organization graded instead; null otherwise. */
    @Column(name = "fallback_reason", length = CODE_LENGTH)
    private String fallbackReason;

    /**
     * Keeps which credential the receipt says graded this inference.
     * @param scope credential scope of the receipt, or null when it did not say
     * @param reason reason the teacher key was skipped, or null when the teacher key (or no fallback) applied
     */
    public void recordCredential(String scope, String reason) {
        this.credentialScope = scope;
        this.fallbackReason = reason;
    }

    /**
     * Records the model that answered, as the receipt reported it.
     * @param model model identity, or null when the receipt did not say
     */
    public void recordModel(String model) {
        this.modelId = model;
    }

    /**
     * Records the exact wire request once; a second different envelope is rejected.
     * @param version transport contract version
     * @param body exact entity-body text
     * @param sha256 hash of those exact UTF-8 bytes
     */
    public void recordWireRequest(int version, String body, String sha256) {
        if (body == null || sha256 == null) {
            throw new IllegalArgumentException("The exact wire body and its hash are required");
        }
        if (wireRequestSha256 != null && !wireRequestSha256.equals(sha256)) {
            throw new IllegalStateException("An inference identity cannot be reused with a different wire request");
        }
        if (payloadErasedAt != null) {
            throw new IllegalStateException("The private inference payload has been erased");
        }
        this.wireContractVersion = version;
        this.wireRequestBody = body;
        this.wireRequestSha256 = sha256;
    }

    /**
     * Records, or clears, the policy wait the peer reported for this operation.
     * @param reason policy cause, or null when the operation is not held by policy
     * @param until limit of the wait; ignored without a reason
     */
    public void recordAiWait(String reason, Instant until) {
        boolean held = reason != null && until != null;
        this.aiWaitReason = held ? reason : null;
        this.aiHoldUntil = held ? until : null;
    }

    /**
     * Prepares a rejected attempt to be sent again under the next attempt number, keeping the ledger identity.
     * The retained prompt bytes are reused; only the dispatch fence, the outcome and the retained wire body are
     * cleared, because the next call travels under a new wire identity. The claim of the worker that recorded
     * the rejection is released with the reschedule.
     * @param now reset time
     * @param dueAt earliest instant of the next send
     */
    public void resetForRetry(Instant now, Instant dueAt) {
        requirePayload();
        if (state != GradingInferenceState.REJECTED) {
            throw new IllegalStateException("Only a rejected inference can be prepared for another attempt");
        }
        attemptNo = Math.incrementExact(attemptNo);
        state = GradingInferenceState.PREPARED;
        dispatchToken = null;
        dispatchCount = 0;
        outcomeSnapshot = null;
        outcomeCode = null;
        wireContractVersion = null;
        wireRequestBody = null;
        wireRequestSha256 = null;
        updatedAt = now;
        attemptStartedAt = now;
        rescheduleRecovery(GradingRecoveryAction.RETRY_DISPATCH, dueAt);
    }

    /**
     * Instant the current attempt began, which is what the external-operation window is measured from.
     * @return the start of the latest retry, or the reservation time while the first attempt is running
     */
    public Instant currentAttemptStartedAt() {
        return attemptStartedAt != null ? attemptStartedAt : createdAt;
    }

    /**
     * Replaces the repair note with the schema violations of the latest rejected answer, so the next attempt only
     * ever carries what the immediately previous outcome reported.
     * @param note sanitized violations, one per line; null or blank clears the note
     */
    public void recordRepairNote(String note) {
        requirePayload();
        this.repairNote = note == null || note.isBlank() ? null : note;
    }

    /**
     * Schedules the next bounded action without erasing history.
     * @param action action to run later
     * @param at earliest eligible instant
     */
    public void scheduleRecovery(GradingRecoveryAction action, Instant at) {
        this.recoveryAction = Objects.requireNonNull(action, "A recovery action is required");
        this.recoveryActionAt = Objects.requireNonNull(at, "A recovery instant is required");
    }

    /**
     * Reschedules after a claimed action was handled and releases the claim in the same write, so the row
     * is claimable again at its next due instant instead of staying fenced until the claim window ends. The
     * claim is only dropped here: another worker can take the action again only through the atomic claim
     * update, and only once it is due.
     * @param action next action
     * @param at earliest eligible instant
     */
    public void rescheduleRecovery(GradingRecoveryAction action, Instant at) {
        scheduleRecovery(action, at);
        this.recoveryClaimToken = null;
        this.recoveryClaimedUntil = null;
    }

    /** Clears the schedule once the action was handled, so it cannot run twice. */
    public void clearRecovery() {
        this.recoveryAction = GradingRecoveryAction.NONE;
        this.recoveryActionAt = null;
        this.recoveryClaimToken = null;
        this.recoveryClaimedUntil = null;
    }

    /**
     * Records the one-time teacher notice.
     * @param now notice instant
     * @return whether this call performed the notice
     */
    public boolean markTeacherNotified(Instant now) {
        if (teacherNotifiedAt != null) {
            return false;
        }
        this.teacherNotifiedAt = Objects.requireNonNull(now, "A notice instant is required");
        return true;
    }

    @Override
    public final boolean isNew() {
        return newEntity;
    }

    /** Marks loaded and inserted rows so subsequent persistence cannot reinsert them. */
    @PostLoad
    @PostPersist
    void markPersisted() {
        newEntity = false;
    }

    /**
     * Captures input once; persistence service validates its authoritative ownership before construction.
     * @param request prepared immutable input
     * @param execution owned local execution identity
     * @param snapshot complete serialized input
     * @param prompt exact rendered prompt parts
     * @param now reservation time
     */
    public LlmGradingInferenceEntity(GradingInferenceRequest request, UUID execution, String snapshot, RenderedPrompt prompt, Instant now) {
        id = request.inferenceId();
        attemptId = request.selection().attemptId();
        practicalChallengeId = request.selection().challengeId();
        llmGradingVersionId = request.selection().rubric().versionId();
        executionId = execution;
        generation = 1;
        submittedSha = request.submission().submittedSha();
        sandboxExecutionId = request.execution().sandboxExecutionId();
        payloadHash = request.payloadHash();
        inputSnapshot = snapshot;
        promptTemplateVersion = prompt.templateVersion();
        systemInstructions = prompt.systemInstructions();
        promptInputJson = prompt.inputJson();
        outputSchemaJson = prompt.outputSchemaJson();
        state = GradingInferenceState.PREPARED;
        createdAt = now;
        updatedAt = now;
    }

    /**
     * Binds a new private reservation to its original item operation.
     * @param item claimed coordinator operation
     */
    public void bindPlanOperation(GradingPlanRunItemEntity item) {
        UUID operationId = item.getId();
        if (!newEntity || state != GradingInferenceState.PREPARED || planOperationId != null || !id.equals(operationId)) {
            throw new IllegalStateException("Only a new matching inference can capture its original plan operation");
        }
        planRunId = item.getRunId();
        planVersionId = item.getPlanVersionId();
        planItemId = item.getItemId();
        planOperationId = operationId;
    }

    /**
     * Commits exclusive dispatch ownership without contacting any provider.
     * @param now claim time
     * @return whether this state permits a new claim of the same inference identity
     */
    public boolean claim(Instant now) {
        if (payloadErasedAt != null || correctionFinalizedAt != null || retentionHold || feedbackDraftOpen
                || state != GradingInferenceState.PREPARED && state != GradingInferenceState.NOT_DISPATCHED) {
            return false;
        }
        dispatchToken = UUID.randomUUID();
        dispatchCount = Math.incrementExact(dispatchCount);
        state = GradingInferenceState.DISPATCHING;
        updatedAt = now;
        return true;
    }

    /**
     * Stores a callback under the same fence, preserving known results and cancellation.
     * @param token original claim fence
     * @param next completed, rejected, unknown or confirmed non-dispatched outcome
     * @param snapshot private validated output, or null
     * @param code sanitized diagnostic, or null
     * @param now callback time
     */
    public void finish(UUID token, GradingInferenceState next, String snapshot, String code, Instant now) {
        requirePayload();
        if (token == null || !token.equals(dispatchToken)) {
            throw new IllegalStateException("The inference dispatch claim is stale");
        }
        if (next != GradingInferenceState.COMPLETED && next != GradingInferenceState.REJECTED
                && next != GradingInferenceState.UNKNOWN && next != GradingInferenceState.NOT_DISPATCHED) {
            throw new IllegalArgumentException("The inference callback outcome is invalid");
        }
        if (state == GradingInferenceState.CANCELLED) {
            if (snapshot != null) {
                if (outcomeSnapshot != null && !outcomeSnapshot.equals(snapshot)) {
                    throw new IllegalStateException("The retained inference result cannot be replaced");
                }
                outcomeSnapshot = snapshot;
                updatedAt = now;
            }
            return;
        }
        if (state != GradingInferenceState.DISPATCHING && state != GradingInferenceState.UNKNOWN) {
            if (next == GradingInferenceState.UNKNOWN
                    || state == next && Objects.equals(outcomeSnapshot, snapshot) && Objects.equals(outcomeCode, code)) {
                return;
            }
            throw new IllegalStateException("The retained inference outcome cannot be replaced");
        }
        state = next;
        outcomeSnapshot = snapshot;
        outcomeCode = code;
        updatedAt = now;
    }

    /**
     * Turns a completed attempt whose output cannot be published into a rejected one, so it can be sent again.
     * The output is dropped: it is never published, and the next attempt replaces it.
     * @param code bounded rejection code
     * @param note sanitized instruction for the next attempt, or null
     * @param now rejection time
     */
    public void rejectCompleted(String code, String note, Instant now) {
        requirePayload();
        if (planOperationId == null || state != GradingInferenceState.COMPLETED) {
            throw new IllegalStateException("Only a completed plan operation can be rejected after its review");
        }
        state = GradingInferenceState.REJECTED;
        outcomeSnapshot = null;
        outcomeCode = Objects.requireNonNull(code, "A rejection code is required");
        recordRepairNote(note);
        updatedAt = now;
    }

    /**
     * Gives up on an attempt whose outcome never became known, so it can be sent again under a new identity.
     * Only a plan operation that is still uncertain can be abandoned; a known outcome is never replaced.
     * @param now abandonment time
     */
    public void abandonUncertain(Instant now) {
        requirePayload();
        if (planOperationId == null
                || state != GradingInferenceState.UNKNOWN && state != GradingInferenceState.DISPATCHING) {
            throw new IllegalStateException("Only an uncertain plan operation can be abandoned");
        }
        state = GradingInferenceState.REJECTED;
        outcomeSnapshot = null;
        outcomeCode = "OUTCOME_UNKNOWN";
        aiWaitReason = null;
        aiHoldUntil = null;
        updatedAt = now;
        clearRecovery();
    }

    /**
     * Stops future claims without deleting a previously recorded result or authorizing publication.
     * @param now cancellation time
     */
    public void cancel(Instant now) {
        requirePayload();
        if (state != GradingInferenceState.CANCELLED) {
            state = GradingInferenceState.CANCELLED;
            updatedAt = now;
        }
    }

    /**
     * Records finality or a review hold. Only trusted correction lifecycle code may call this method.
     * @param finalizedAt definitive correction time, or null while correction/review is pending
     * @param hold whether a review or appeal prevents erasure
     * @param now trusted current time
     * @return false if copies were already erased; subsequent academic reviews must remain possible
     */
    public boolean recordRetentionBoundary(Instant finalizedAt, boolean hold, Instant now) {
        if (payloadErasedAt != null) {
            return false;
        }
        if (finalizedAt != null && finalizedAt.isAfter(now)) {
            throw new IllegalArgumentException("The definitive correction time cannot be in the future");
        }
        correctionFinalizedAt = finalizedAt;
        retentionHold = hold;
        return true;
    }

    /** Rejects access/replay after erasure instead of rebuilding input from current content. */
    public void requirePayload() {
        if (payloadErasedAt != null) {
            throw new IllegalStateException("The private inference payload has been erased");
        }
    }

    /**
     * Maintains feedback-draft protection without clearing unrelated review holds or recreating erased payload.
     * @param open whether any teacher feedback draft remains
     */
    public void setFeedbackDraftOpen(boolean open) {
        feedbackDraftOpen = payloadErasedAt == null && open;
    }
}
