package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.LlmGradingFeedbackEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingInferenceEntity;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanConflictException;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunItemJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Shared feedback editing ownership, retaining legacy and global retention integrity. */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
@SuppressWarnings("PMD.CommentSize")
public class GradingFeedbackOwnerService {
    /** Exact original run and frozen SHA, including deterministic-only plans. */
    private final GradingPlanRunJpaRepository runs;
    /** Persisted item states, to tell the AI criteria that are still pending. */
    private final GradingPlanRunItemJpaRepository items;
    /** Real retained operations, never fabricated academic owners. */
    private final LlmGradingInferenceJpaRepository inferences;
    /** Existing retention mutation joins the academic transaction. */
    private final LlmGradingRetentionService retention;
    /** Fresh state after acquiring run/inference locks. */
    private final EntityManager em;

    /**
     * Protects every real component while any teacher draft is open.
     * @param feedback owning publication; caller holds its attempt lock
     * @param open whether at least one private draft exists
     */
    public void setDraftOpen(LlmGradingFeedbackEntity feedback, boolean open) {
        owners(feedback).forEach(row -> row.setFeedbackDraftOpen(open));
    }

    /**
     * Restarts finality only for real retained operations, preserving unrelated holds.
     * @param feedback effective academic publication under its attempt lock
     */
    public void recordBoundary(LlmGradingFeedbackEntity feedback) {
        Set<UUID> pending = feedback.getPlanRunId() == null ? Set.of()
                : Set.copyOf(items.findPendingAiOperations(feedback.getPlanRunId()));
        // An AI criterion that is still pending keeps its input: its answer is yet to be graded and accepted.
        owners(feedback).stream().filter(row -> !pending.contains(row.getId()))
                .forEach(row -> retention.recordCorrectionBoundary(row.getId(), feedback.getPublishedAt(), row.isRetentionHold()));
    }

    /**
     * Resolves the original source anchor even when a plan has no inference.
     * @param feedback owning feedback under its attempt lock
     * @return original submitted SHA
     */
    public String submittedSha(LlmGradingFeedbackEntity feedback) {
        if (feedback.getPlanRunId() == null) {
            return owners(feedback).getFirst().getSubmittedSha();
        }
        var run = runs.findLocked(feedback.getPlanRunId()).orElseThrow();
        em.refresh(run, LockModeType.PESSIMISTIC_WRITE);
        return run.getSubmittedSha();
    }

    private List<LlmGradingInferenceEntity> owners(LlmGradingFeedbackEntity feedback) {
        if (feedback.getPlanRunId() == null) {
            var inference = inferences.findByIdForUpdate(feedback.getId()).orElseThrow();
            em.refresh(inference, LockModeType.PESSIMISTIC_WRITE);
            return List.of(inference);
        }
        var run = runs.findLocked(feedback.getPlanRunId()).orElseThrow();
        em.refresh(run, LockModeType.PESSIMISTIC_WRITE);
        if (!run.getAttemptId().equals(feedback.getAttemptId())) {
            throw new GradingPlanConflictException("The global feedback owner is invalid");
        }
        var result = inferences.findAllByPlanRunIdOrderById(run.getId());
        result.forEach(row -> em.refresh(row, LockModeType.PESSIMISTIC_WRITE));
        return result;
    }
}
