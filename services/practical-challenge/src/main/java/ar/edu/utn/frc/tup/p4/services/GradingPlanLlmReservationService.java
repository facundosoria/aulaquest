package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelection;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceSnapshotCodec;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPromptRenderer;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryAction;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunItemEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingInferenceEntity;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionType;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanConflictException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ExecutionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanLlmProjectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingPromptApprovalJpaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Original plan reservations in the shared ledger, without dispatch or publication. */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanLlmReservationService {
    /** Same immutable private-input codec as legacy. */
    private static final GradingInferenceSnapshotCodec CODEC = new GradingInferenceSnapshotCodec();
    /** Same strict prompt policy and output schema. */
    private static final GradingPromptRenderer RENDERER = new GradingPromptRenderer();
    /** Shared existing ledger, not a second provider state machine. */
    private final LlmGradingInferenceJpaRepository inferences;
    /** Exact original item projection. */
    private final GradingPlanLlmProjectionJpaRepository projections;
    /** Original explicit acknowledgement, never inferred from an editable selector. */
    private final LlmGradingPromptApprovalJpaRepository approvals;
    /** Loads the exact immutable rubric content. */
    private final LlmGradingVersionService versions;
    /** Already locked and refreshed by the coordinator. */
    private final AttemptJpaRepository attempts;
    /** Original local execution rather than latest sandbox-run fallback. */
    private final ExecutionJpaRepository executions;

    /**
     * Inserts or replays only the original independently owned reservation.
     * Caller holds attempt/run locks and has checked tier/lease/teacher authority.
     *
     * <p>The reservation schedules its own recovery action, so the existing inference dispatcher
     * sends the retained bytes once the item operation exists. Nothing is sent from here: the
     * recovery path owns the peer call, its fence and its retries.
     * @param run original frozen delivery
     * @param item original LLM operation
     * @param request trusted prepared input, never HTTP output
     * @param now reservation time
     * @return stable inference identity equal to the original item operation
     */
    public UUID reserve(GradingPlanRunEntity run, GradingPlanRunItemEntity item, GradingInferenceRequest request, Instant now) {
        var binding = projections.findByPlanVersionIdAndItemId(run.getPlanVersionId(), item.getItemId())
                .orElseThrow(() -> conflict("The original LLM item projection is unavailable"));
        if (request == null || !item.getId().equals(request.inferenceId())
                || !binding.getLlmGradingVersionId().equals(request.selection().rubric().versionId())
                || !approvals.existsById(binding.getLlmGradingVersionId())) {
            throw conflict("An original acknowledged item projection and operation are required");
        }
        requireFrozenInput(run, request);
        var canonical = new GradingInferenceRequest(item.getId(), new RepositoryGradingSelection(run.getAttemptId(),
                request.selection().challengeId(), RepositoryGradingSelection.Mode.LLM,
                versions.find(binding.getLlmGradingVersionId())), request.submission(), request.execution(),
                request.refactoringEvidence(), request.feedbackLanguage());
        if (!canonical.payloadHash().equals(request.payloadHash())) {
            throw conflict("The prepared rubric differs from its original item projection");
        }
        var existing = inferences.findByIdForUpdate(item.getId()).orElse(null);
        if (existing != null) {
            if (!item.getId().equals(existing.getPlanOperationId()) || !run.getId().equals(existing.getPlanRunId())
                    || !request.payloadHash().equals(existing.getPayloadHash())) {
                throw conflict("An item operation cannot be reused with different original input");
            }
            return existing.getId();
        }
        if (item.getState() == GradingPlanItemResult.State.WAITING_EXTERNAL) {
            throw conflict("The original handed-off inference is unavailable; it cannot be reconstructed");
        }
        var row = new LlmGradingInferenceEntity(canonical, run.getExecutionId(), CODEC.encode(canonical), RENDERER.render(canonical), now);
        row.bindPlanOperation(item);
        row.scheduleRecovery(GradingRecoveryAction.RETRY_DISPATCH, now);
        return inferences.saveAndFlush(row).getId();
    }

    private void requireFrozenInput(GradingPlanRunEntity run, GradingInferenceRequest request) {
        var attempt = attempts.findByIdWithChallenge(run.getAttemptId()).orElseThrow();
        var execution = executions.findById(run.getExecutionId()).orElseThrow();
        if (execution.getType() != ExecutionType.SUBMIT || execution.getStatus() != ExecutionStatus.DONE
                || !run.getAttemptId().equals(execution.getAttempt().getId())) {
            throw conflict("The original completed submission execution is no longer available");
        }
        var submission = request.submission();
        if (!run.getAttemptId().equals(request.selection().attemptId())
                || !attempt.getPracticalChallenge().getId().equals(request.selection().challengeId())
                || !run.getSubmittedSha().equals(submission.submittedSha())
                || !Objects.equals(attempt.getFrozenStatement(), submission.statement())
                || !Objects.equals(attempt.getFrozenLanguage(), submission.language().name())
                || !Objects.equals(attempt.getCourseCohortId(), submission.courseCohortId())
                || (!run.isRetest() && !Objects.equals(execution.getSandboxExecutionId(),
                        request.execution().sandboxExecutionId()))) {
            throw conflict("The input does not match the original frozen plan delivery");
        }
    }

    private static GradingPlanConflictException conflict(String message) {
        return new GradingPlanConflictException(message);
    }
}
