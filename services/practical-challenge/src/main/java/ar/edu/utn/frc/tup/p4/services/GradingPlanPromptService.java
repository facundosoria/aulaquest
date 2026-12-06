package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanLlmProjectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanSelectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Plan prompts of the teachers of the challenge: viewers read the previews, editors approve them. They reuse
 * exact-version approval; the last approval activates the candidate.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanPromptService {
    /** Original plan ownership. */
    private final GradingPlanVersionJpaRepository plans;
    /** Immutable criterion-to-prompt bindings. */
    private final GradingPlanLlmProjectionJpaRepository projections;
    /** Existing approval store and renderer boundary. */
    private final LlmGradingPromptReviewService review;
    /** Shared authoring and approval lock. */
    private final PracticalChallengeJpaRepository challenges;
    /** Refreshes creator authority after waiting for the lock. */
    private final EntityManager em;
    /** Candidate and active pointers. */
    private final GradingPlanSelectionJpaRepository selections;
    /** Runnable check and activation of the candidate. */
    private final GradingPlanPromptApprovals approvals;
    /** Reads the plan after the approvals so the caller gets the resulting candidate and active pointers. */
    private final GradingPlanAuthoringService authoring;
    /** Course-cohort access rule: view to read the previews, edit to approve. */
    private final ChallengeAccessPolicy challengeAccess;

    /** Organization ownership for plan authoring; absent in slices without the authorization wiring. */
    private OrganizationAccess organizationAccess;

    /**
     * Wires organization checks for plan authoring.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Lists private previews for an exact authorized plan.
     * @param challengeId owning challenge
     * @param caller authenticated teacher who may view the challenge
     * @param planId exact immutable plan
     * @return original per-item prompts, empty for deterministic-only plans
     */
    @Transactional(readOnly = true)
    public List<GradingPlanViews.Prompt> previews(String challengeId, String caller, UUID planId) {
        requireOwnedPlan(challengeId, caller, planId, false);
        return projections.findByPlanVersionIdOrderByItemId(planId).stream().map(binding -> new GradingPlanViews.Prompt(
                planId, binding.getItemId(), review.preview(challengeId, caller, binding.getLlmGradingVersionId()))).toList();
    }

    /**
     * Acknowledges only the original criterion's displayed version and hash.
     * @param challengeId owning challenge
     * @param caller authenticated teacher who may edit the challenge
     * @param planId exact immutable plan
     * @param itemId original criterion
     * @param request displayed prompt identity and fingerprint
     * @return existing first acknowledgement; when it completes the current candidate, that
     *         candidate becomes the active version in the same transaction
     */
    @Transactional
    public GradingPlanViews.Prompt approve(String challengeId, String caller, UUID planId, String itemId,
            LlmGradingPromptApprovalRequest request) {
        requireOwnedPlan(challengeId, caller, planId, true);
        var binding = projections.findByPlanVersionIdAndItemId(planId, itemId)
                .orElseThrow(() -> new PracticalChallengeNotFoundException(challengeId));
        if (!binding.getLlmGradingVersionId().equals(request.rubricVersionId())) {
            throw new GradingPlanConflictException("The displayed prompt does not belong to this plan item");
        }
        var prompt = new GradingPlanViews.Prompt(planId, itemId, review.approve(challengeId, caller, request));
        selections.findById(challengeId).ifPresent(selection -> {
            em.refresh(selection);
            if (planId.equals(selection.getCandidateVersionId())) {
                approvals.activateCandidateIfRunnable(selection);
            }
        });
        return prompt;
    }

    /**
     * Approves every prompt of a saved plan that still waits, in one transaction, and activates the
     * candidate when those approvals leave it runnable. The teacher reviews the plan prompt as one
     * document; the backend still binds each approval to the exact rendered prompt of its item.
     * @param challengeId owning challenge
     * @param caller authenticated teacher who may edit the challenge
     * @param planId exact immutable plan
     * @return plan state after the approvals, with the candidate active when it became runnable
     */
    @Transactional
    public GradingPlanViews.Authoring approveAll(String challengeId, String caller, UUID planId) {
        requireOwnedPlan(challengeId, caller, planId, true);
        approvals.approvePending(challengeId, planId, caller);
        selections.findById(challengeId).ifPresent(selection -> {
            em.refresh(selection);
            if (planId.equals(selection.getCandidateVersionId())) {
                approvals.activateCandidateIfRunnable(selection);
            }
        });
        em.flush();
        return authoring.read(challengeId, caller);
    }

    private void requireOwnedPlan(String challengeId, String caller, UUID planId, boolean edit) {
        var challenge = (edit ? challenges.findByIdForReferenceUpdate(challengeId) : challenges.findById(challengeId))
                .orElseThrow(() -> missingChallenge(challengeId));
        if (edit) {
            em.refresh(challenge);
            challengeAccess.requireEdit(challenge, caller);
        } else {
            challengeAccess.requireView(challenge, caller);
        }
        plans.findById(planId).filter(plan -> plan.getChallengeId().equals(challengeId))
                .orElseThrow(() -> new PracticalChallengeNotFoundException(challengeId));
    }

    private RuntimeException missingChallenge(String challengeId) {
        var missing = new PracticalChallengeNotFoundException(challengeId);
        return organizationAccess == null ? missing : organizationAccess.missingResource(missing);
    }
}
