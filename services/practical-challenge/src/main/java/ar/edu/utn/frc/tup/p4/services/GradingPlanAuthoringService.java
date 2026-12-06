package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews;
import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanSelectionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanSelectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable authoring of the grading plan by the teachers of the challenge: whoever may view it reads
 * the plan, whoever may edit it saves one. Saving activates the new version when none of its AI prompts
 * awaits approval; otherwise it stays the candidate until the last prompt is approved. It never
 * invokes an evaluator and never touches attempts already opened.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanAuthoringService {
    /** Internal codec; HTTP naming strategies are never changed. */
    private static final JsonMapper JSON = JsonMapper.builder().build();
    /** Serializes edits on the existing challenge row. */
    private final PracticalChallengeJpaRepository challenges;
    /** Immutable source lookup. */
    private final GradingPlanVersionJpaRepository versions;
    /** Separate candidate and active pointers. */
    private final GradingPlanSelectionJpaRepository selections;
    /** INSERT-only version and derived item allocation. */
    private final EntityManager em;
    /** Resolves all defaults before persistence. */
    private final GradingPlanNormalizer normalizer;
    /** Private prompt derivation, without selecting the legacy evaluator. */
    private final GradingPlanProjectionService projections;
    /** Runnable check and activation of the candidate. */
    private final GradingPlanPromptApprovals approvals;
    /** Course-cohort access rule: view to read, edit to save. */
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
     * Reads only after checking the caller may view the challenge, including for unconfigured challenges.
     * @param challengeId owning challenge
     * @param caller authenticated teacher
     * @return separate candidate and active versions, without implicit defaults
     */
    @Transactional(readOnly = true)
    public GradingPlanViews.Authoring read(String challengeId, String caller) {
        challengeAccess.requireView(challenges.findByIdWithType(challengeId)
                .orElseThrow(() -> missingChallenge(challengeId)), caller);
        return selections.findById(challengeId).map(this::view).orElse(new GradingPlanViews.Authoring(null, null, List.of()));
    }

    /**
     * Saves a complete conditional candidate in one transaction; existing versions remain unchanged.
     * @param challengeId owning challenge
     * @param caller authenticated teacher who may edit the challenge
     * @param request complete content and optimistic precondition
     * @return current candidate, reusing its identity for equivalent content
     */
    @Transactional
    public GradingPlanViews.Authoring save(String challengeId, String caller, GradingPlanViews.WriteRequest request) {
        var challenge = challenges.findByIdForReferenceUpdate(challengeId)
                .orElseThrow(() -> missingChallenge(challengeId));
        em.refresh(challenge);
        challengeAccess.requireEdit(challenge, caller);
        if (request == null) {
            throw new InvalidEvaluationRubricException("A complete grading plan is required");
        }
        var selection = selections.findById(challengeId).orElse(null);
        if (selection != null) {
            em.refresh(selection);
        }
        UUID current = selection == null ? null : selection.getCandidateVersionId();
        if (!Objects.equals(current, request.expectedCandidateVersionId())) {
            throw new GradingPlanConflictException("The candidate changed; reload before saving");
        }
        var document = normalizer.normalize(request.document(), isRefactoring(challenge));
        requireCompatible(challenge, document);
        String content = JSON.writeValueAsString(document);
        String template = document.items().stream().anyMatch(item -> item.source() == GradingPlan.Source.NON_DETERMINISTIC)
                ? DefaultGradingRubric.PROMPT_TEMPLATE_VERSION : "";
        String hash = hash(GradingPlanNormalizer.POLICY_VERSION + "\n" + template + "\n" + content);
        if (current != null && ownedVersion(current, challengeId).getContentHash().equals(hash)) {
            approveIfAsked(request, challengeId, current, caller);
            approvals.activateCandidateIfRunnable(selection);
            em.flush();
            return view(selection);
        }
        int number = versions.findFirstByChallengeIdOrderByVersionDesc(challengeId)
                .map(previous -> Math.incrementExact(previous.getVersion())).orElse(1);
        var version = new GradingPlanVersionEntity(UUID.randomUUID(), challengeId, number, content, hash, caller,
                GradingPlanNormalizer.POLICY_VERSION);
        em.persist(version);
        document.policy().items().forEach(item -> em.persist(new GradingPlanItemEntity(version.getId(), item)));
        em.flush();
        projections.create(version, document);
        if (selection == null) {
            selection = new GradingPlanSelectionEntity(challengeId, version.getId());
            em.persist(selection);
        } else {
            selection.selectCandidate(version.getId());
        }
        approveIfAsked(request, challengeId, version.getId(), caller);
        approvals.activateCandidateIfRunnable(selection);
        em.flush();
        return view(selection);
    }

    private void approveIfAsked(GradingPlanViews.WriteRequest request, String challengeId, UUID planVersionId,
            String caller) {
        if (Boolean.TRUE.equals(request.approvePrompts())) {
            approvals.approvePending(challengeId, planVersionId, caller);
        }
    }

    private GradingPlanViews.Authoring view(GradingPlanSelectionEntity selection) {
        return new GradingPlanViews.Authoring(versionView(selection.getCandidateVersionId(), selection.getChallengeId()),
                selection.getActiveVersionId() == null ? null : versionView(selection.getActiveVersionId(), selection.getChallengeId()),
                approvals.pendingItemIds(selection.getChallengeId(), selection.getCandidateVersionId()));
    }

    private GradingPlanViews.Version versionView(UUID identity, String owner) {
        var version = ownedVersion(identity, owner);
        return new GradingPlanViews.Version(version.getId(), version.getVersion(), version.getCreatedAt(),
                JSON.readValue(version.getDocumentContent(), GradingPlanDocument.class));
    }

    private GradingPlanVersionEntity ownedVersion(UUID identity, String owner) {
        return versions.findById(identity).filter(version -> owner.equals(version.getChallengeId()))
                .orElseThrow(() -> new IllegalStateException("The grading plan version owner is invalid"));
    }

    private RuntimeException missingChallenge(String challengeId) {
        var missing = new PracticalChallengeNotFoundException(challengeId);
        return organizationAccess == null ? missing : organizationAccess.missingResource(missing);
    }

    static boolean isRefactoring(PracticalChallengeEntity challenge) {
        var type = challenge.getChallengeType();
        return type != null && PracticalChallengeCatalog.typeOfId(type.getId())
                .filter(ChallengeType.REFACTORING::equals).isPresent();
    }

    static void requireCompatible(PracticalChallengeEntity challenge, GradingPlanDocument document) {
        var type = challenge.getChallengeType();
        ChallengeType kind = type == null ? null : PracticalChallengeCatalog.typeOfId(type.getId()).orElse(null);
        if (kind == null || kind.isInline() || kind == ChallengeType.SOKOBAN_CODE_GATES
                || kind == ChallengeType.ARCHITECTURE_AND_MICROSERVICES_MODELING || type.getProfile() == null
                || type.getProfile().getLanguage() == null
                || !document.language().name().equals(type.getProfile().getLanguage().getName())) {
            throw new InvalidEvaluationRubricException("Grading plans require a compatible repository programming challenge");
        }
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }
}
