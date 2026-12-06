package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanSelectionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanConflictException;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanLlmProjectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanVersionJpaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Decides whether a saved plan version can run and activates it when it can.
 *
 * <p>A version can run when none of its AI criteria has an unapproved prompt; a plan without AI
 * criteria is therefore always runnable. Activation only moves the selection pointer: attempts
 * already opened keep the version they were pinned to, and only attempts created afterwards use
 * the newly active one. Callers hold the challenge write lock.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanPromptApprovals {
    /** Immutable criterion-to-prompt bindings. */
    private final GradingPlanLlmProjectionJpaRepository projections;
    /** Saved plan versions, used to prove ownership. */
    private final GradingPlanVersionJpaRepository versions;
    /** Existing exact-content approval check. */
    private final LlmGradingPromptReviewService review;

    /**
     * Lists the AI criteria of a version whose current prompt is not approved yet.
     * @param challengeId owning challenge
     * @param planVersionId exact saved version
     * @return pending item identities in stable order, empty when the version can run
     * @throws GradingPlanConflictException when the version does not belong to the challenge
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<String> pendingItemIds(String challengeId, UUID planVersionId) {
        if (planVersionId == null) {
            return List.of();
        }
        versions.findById(planVersionId).filter(version -> challengeId.equals(version.getChallengeId()))
                .orElseThrow(() -> new GradingPlanConflictException("The plan version does not belong to the challenge"));
        return projections.findByPlanVersionIdOrderByItemId(planVersionId).stream()
                .filter(binding -> !review.isApproved(challengeId, binding.getLlmGradingVersionId()))
                .map(binding -> binding.getItemId()).toList();
    }

    /**
     * Approves, for the creator, the prompt of every AI criterion of a version that is still pending. The
     * fingerprint is the one the saved projection renders now, so what is approved is exactly the content
     * that was just saved. Approvals already given are left as they are.
     * @param challengeId owning challenge
     * @param planVersionId exact saved version
     * @param caller authenticated teacher who may edit the challenge
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void approvePending(String challengeId, UUID planVersionId, String caller) {
        projections.findByPlanVersionIdOrderByItemId(planVersionId).stream()
                .map(binding -> binding.getLlmGradingVersionId())
                .filter(rubricVersionId -> !review.isApproved(challengeId, rubricVersionId))
                .forEach(rubricVersionId -> review.approve(challengeId, caller, new LlmGradingPromptApprovalRequest(
                        rubricVersionId, review.preview(challengeId, caller, rubricVersionId).previewSha256())));
    }

    /**
     * Activates the current candidate when every AI prompt is approved. Idempotent.
     * @param selection locked pointers of the challenge
     * @return true when the candidate is now the active version
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean activateCandidateIfRunnable(GradingPlanSelectionEntity selection) {
        UUID candidate = selection.getCandidateVersionId();
        if (!pendingItemIds(selection.getChallengeId(), candidate).isEmpty()) {
            return false;
        }
        if (!candidate.equals(selection.getActiveVersionId())) {
            selection.activate(candidate);
        }
        return true;
    }
}
