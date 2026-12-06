package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptResponse;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubricVersion;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPromptApprovalException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

/** Reviews exact saved LLM projections independently of legacy evaluator selection. */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class LlmGradingPromptReviewService {

    /** Internal saved-content codec, never a wire naming strategy. */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Immutable challenge-owned content, including future derived projections. */
    private final LlmGradingVersionJpaRepository versions;

    /** Common lock boundary for approval, legacy edits and future plan activation. */
    private final PracticalChallengeJpaRepository challenges;

    /** Existing append-only acknowledgement and fingerprint implementation. */
    private final LlmGradingPromptApprovalService approvals;

    /** Prevents a preloaded challenge from supplying stale creator authority. */
    private final EntityManager entityManager;

    /** Course-cohort access rule: view to read a preview, edit to approve it. */
    private final ChallengeAccessPolicy challengeAccess;

    /** Persisted parent policy for creator-facing preview and acknowledgement. */
    private OrganizationAccess organizationAccess;

    /**
     * Wires staged organization checks without changing trusted internal approval operations.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Reads a preview for a teacher who may view the challenge, without selecting or activating this version.
     * @param challengeId owning challenge
     * @param callerId authenticated teacher
     * @param versionId exact saved projection, not the current legacy selection
     * @return private preview and acknowledgement state
     */
    @Transactional(readOnly = true)
    public LlmGradingPromptResponse preview(String challengeId, String callerId, UUID versionId) {
        challengeAccess.requireView(challenge(challengeId), callerId);
        return approvals.preview(ownedVersion(challengeId, versionId));
    }

    /**
     * Approves exact content, not a plan or the challenge's evaluator selection.
     * @param challengeId owning challenge
     * @param callerId authenticated teacher who may edit the challenge
     * @param request displayed version and fingerprint
     * @return first acknowledgement, preserved on retries
     */
    @Transactional
    public LlmGradingPromptResponse approve(String challengeId, String callerId, LlmGradingPromptApprovalRequest request) {
        challengeAccess.requireEdit(lockedChallenge(challengeId), callerId);
        return approvals.approve(ownedVersion(challengeId, request.rubricVersionId()), callerId, request.previewSha256());
    }

    /**
     * Guards a trusted caller's exact reference inside its activation/start transaction.
     * The caller must authorize and validate its own selected plan; this only checks
     * projection ownership and prompt approval. It never approves a plan or enables AI.
     * @param challengeId owning challenge, locked until the caller commits
     * @param versionId exact reference supplied by the selected configuration
     * @return approved immutable snapshot for the caller to pin
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public GradingRubricVersion requireApproved(String challengeId, UUID versionId) {
        lockedChallenge(challengeId);
        var version = ownedVersion(challengeId, versionId);
        approvals.requireApproved(version);
        return version;
    }

    /**
     * Whether the exact saved projection currently has a matching creator acknowledgement.
     * Never throws for a pending prompt and never approves anything.
     * @param challengeId owning challenge
     * @param versionId exact saved projection
     * @return true when the current preview is approved
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean isApproved(String challengeId, UUID versionId) {
        return approvals.isApproved(ownedVersion(challengeId, versionId));
    }

    private PracticalChallengeEntity challenge(String challengeId) {
        return challenges.findById(challengeId).orElseThrow(() -> missingChallenge(challengeId));
    }

    private PracticalChallengeEntity lockedChallenge(String challengeId) {
        var challenge = challenges.findByIdForReferenceUpdate(challengeId)
                .orElseThrow(() -> missingChallenge(challengeId));
        entityManager.refresh(challenge);
        return challenge;
    }

    private RuntimeException missingChallenge(String challengeId) {
        var missing = new PracticalChallengeNotFoundException(challengeId);
        return organizationAccess == null ? missing : organizationAccess.missingResource(missing);
    }

    private GradingRubricVersion ownedVersion(String challengeId, UUID versionId) {
        if (versionId == null) {
            throw new GradingPromptApprovalException("An exact saved LLM projection version is required");
        }
        var saved = versions.findByIdAndPracticalChallengeId(versionId, challengeId)
                .orElseThrow(() -> new PracticalChallengeNotFoundException(challengeId));
        return new GradingRubricVersion(saved.getId(), saved.getPracticalChallengeId(), saved.getVersion(),
                saved.getPromptTemplateVersion(), JSON.readValue(saved.getRubricContent(), GradingRubric.class));
    }
}
