package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptResponse;
import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubricVersion;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPromptRenderer;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPromptApprovalException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Optional;
import java.util.List;
import java.util.UUID;

/** Owns immutable LLM rubric allocations and configuration capture at repository attempt insertion. */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class LlmGradingVersionService {

    /** Reports ignored role requests without rejecting the student's attempt. */
    private static final Logger LOG = LoggerFactory.getLogger(LlmGradingVersionService.class);

    /** Internal persistence codec; no HTTP naming strategy or student serialization is used. */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Immutable content versions. */
    private final LlmGradingVersionJpaRepository versions;

    /** Serializes teacher edits and attempt insertion on the same challenge row. */
    private final PracticalChallengeJpaRepository challenges;

    /** Persists attempt and captured configuration in a single transaction. */
    private final AttemptJpaRepository attempts;

    /** Exact-reference prompt review; legacy selection is only one caller. */
    private final LlmGradingPromptReviewService promptReviews;

    /** Refreshes preloaded challenge state after acquiring its write lock. */
    private final EntityManager entityManager;

    /** Original plan ownership of the attempt, when the challenge has an active plan. */
    private final GradingPlanActivation plans;
    /** Approval state of the AI criteria of a plan version. */
    private final GradingPlanPromptApprovals planApprovals;
    /** Course-cohort access rule: view to read the prompt, edit to approve or select. */
    private final ChallengeAccessPolicy challengeAccess;

    /** Persisted organization policy for creator-facing authoring, not internal configuration resolution. */
    private OrganizationAccess organizationAccess;

    /**
     * Wires staged authoring checks without changing isolated service construction.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Reads the current private prompt for a teacher who may view the challenge, without allocating a version.
     * @param challengeId owning challenge
     * @param callerId authenticated teacher
     * @return empty until a rubric has been saved
     */
    @Transactional(readOnly = true)
    public Optional<LlmGradingPromptResponse> prompt(String challengeId, String callerId) {
        var challenge = challenges.findById(challengeId)
                .orElseThrow(() -> missingChallenge(challengeId));
        challengeAccess.requireView(challenge, callerId);
        requireRepositoryProgramming(challenge);
        return challenge.getLlmGradingVersionId() == null ? Optional.empty()
                : Optional.of(promptReviews.preview(challengeId, callerId, challenge.getLlmGradingVersionId()));
    }

    /**
     * Rejects stale browser acknowledgements atomically against rubric edits and attempt insertion.
     * @param challengeId owning challenge
     * @param callerId authenticated teacher who may edit the challenge
     * @param request exact displayed version and fingerprint
     * @return idempotently recorded approval
     */
    @Transactional
    public LlmGradingPromptResponse approvePrompt(String challengeId, String callerId, LlmGradingPromptApprovalRequest request) {
        var challenge = lockedChallenge(challengeId);
        challengeAccess.requireEdit(challenge, callerId);
        requireRepositoryProgramming(challenge);
        if (!request.rubricVersionId().equals(challenge.getLlmGradingVersionId())) {
            throw new GradingPromptApprovalException("The selected rubric changed; review the current prompt before approval");
        }
        return promptReviews.approve(challengeId, callerId, request);
    }

    /**
     * Selects new content without mutating any earlier version or activating AI grading.
     * @param challengeId owning challenge
     * @param callerId authenticated teacher who may edit the challenge
     * @param rubric validated content, including private teacher sections
     * @return exact selected snapshot
     */
    @Transactional
    public GradingRubricVersion select(String challengeId, String callerId, GradingRubric rubric) {
        PracticalChallengeEntity challenge = lockedChallenge(challengeId);
        challengeAccess.requireEdit(challenge, callerId);
        requireRepositoryProgramming(challenge);
        if (rubric == null) {
            throw new IllegalArgumentException("Rubric content is required");
        }
        String promptTemplate = promptTemplateFor(challenge);
        if (challenge.getLlmGradingVersionId() != null) {
            GradingRubricVersion current = ownedVersion(challenge.getLlmGradingVersionId(), challengeId);
            if (sameContent(current.rubric(), rubric)
                    && promptTemplate.equals(current.promptTemplateVersion())) {
                return current;
            }
        }
        int number = versions.findFirstByPracticalChallengeIdOrderByVersionDesc(challengeId)
                .map(previous -> Math.incrementExact(previous.getVersion())).orElse(1);
        LlmGradingVersionEntity saved = versions.saveAndFlush(LlmGradingVersionEntity.builder()
                .id(UUID.randomUUID()).practicalChallengeId(challengeId).version(number)
                .promptTemplateVersion(promptTemplate)
                .rubricContent(JSON.writeValueAsString(rubric)).createdAt(Instant.now()).build());
        challenge.selectLlmGradingVersion(saved);
        return snapshot(saved);
    }

    /**
     * Fixes the evaluator new attempts of this challenge must use. It never changes an
     * attempt that is already inserted, and selecting it does not call any model.
     * @param challengeId owning challenge
     * @param callerId authenticated teacher who may edit the challenge
     * @param evaluator explicitly selected evaluator
     */
    @Transactional
    public void selectEvaluator(String challengeId, String callerId, GradingEvaluator evaluator) {
        PracticalChallengeEntity challenge = lockedChallenge(challengeId);
        challengeAccess.requireEdit(challenge, callerId);
        requireRepositoryProgramming(challenge);
        if (evaluator == null) {
            throw new IllegalArgumentException("An explicit grading evaluator is required");
        }
        if (evaluator == GradingEvaluator.LLM && challenge.getLlmGradingVersionId() == null) {
            throw new InvalidEvaluationRubricException("LLM grading requires configured rubric content");
        }
        if (evaluator == GradingEvaluator.LLM) {
            promptReviews.requireApproved(challengeId, challenge.getLlmGradingVersionId());
        }
        challenge.selectGradingEvaluator(evaluator);
    }

    /**
     * Reads the evaluator configured for new attempts without resolving course permission.
     * @param challengeId authorized challenge
     * @return configured evaluator, INTERNAL when the row predates explicit selection
     */
    @Transactional(readOnly = true)
    public GradingEvaluator currentEvaluator(String challengeId) {
        PracticalChallengeEntity challenge = challenges.findById(challengeId)
                .orElseThrow(() -> new PracticalChallengeNotFoundException(challengeId));
        return challenge.getGradingEvaluator() == null ? GradingEvaluator.INTERNAL : challenge.getGradingEvaluator();
    }

    /**
     * Captures the selected configuration before asynchronous workspace provisioning begins.
     * Null selections deliberately remain null: old or unconfigured attempts must never pick up later edits.
     *
     * <p>An active canonical plan owns the attempt with its own pinned version, so the frozen
     * requirements are captured here without requiring the legacy rubric selection: a plan
     * deterministic-only challenge has no prompt to approve, and a mixed plan approves its own
     * criterion projections rather than the challenge-wide legacy prompt.
     * @param attempt new repository attempt, not a retry or persisted row
     * @return persisted attempt with its immutable configuration reference
     */
    @Transactional
    public AttemptEntity persistNewAttempt(AttemptEntity attempt) {
        return persistNewAttempt(attempt, null);
    }

    /**
     * Persists a new repository attempt, optionally applying the AI roles the node requested.
     *
     * <p>{@code aiRoles == null} keeps the legacy contract: the challenge selection, or its active
     * canonical plan, decides the evaluator. A non-null list is the node override: it must contain
     * {@code CORRECTOR} for the model evaluator, otherwise the attempt is pinned {@code INTERNAL}
     * even when the challenge or its active plan selects {@code LLM}. Unknown role names are
     * ignored. {@code CORRECTOR} without a rubric or without its approved prompt is answered
     * {@code INTERNAL} with a warning, never with a rejected start.
     * @param attempt new repository attempt, not a retry or persisted row
     * @param aiRoles requested role names, or {@code null} when the caller sends no override
     * @return persisted attempt with its immutable evaluator and rubric reference
     */
    @Transactional
    public AttemptEntity persistNewAttempt(AttemptEntity attempt, List<String> aiRoles) {
        if (attempt == null || !attempt.isNew() || attempt.answersInDatabase()) {
            throw new IllegalStateException("Only a new repository attempt can capture an LLM grading version");
        }
        if (attempt.getLlmGradingVersionId() != null) {
            throw new IllegalStateException("The attempt grading version must be selected by the server");
        }
        PracticalChallengeEntity current = lockedChallenge(attempt.getPracticalChallenge().getId());
        if (aiRoles != null && !requestsCorrector(aiRoles)) {
            attempt.pinGradingEvaluator(GradingEvaluator.INTERNAL);
            return attempts.saveAndFlush(attempt);
        }
        var activePlan = plans.activePlan(current.getId());
        if (activePlan.isPresent()) {
            return persistPlanAttempt(attempt, current, activePlan.get());
        }
        GradingEvaluator evaluator = aiRoles == null
                ? configuredEvaluator(current)
                : correctorEvaluator(current, attempt.getId());
        if (evaluator == GradingEvaluator.LLM) {
            pinLegacyLlmConfiguration(attempt, current);
        }
        attempt.pinGradingEvaluator(evaluator);
        return attempts.saveAndFlush(attempt);
    }

    /**
     * Persists a new inline attempt, whose answer lives in its own row.
     *
     * <p>Inline challenges are graded internally, so {@code CORRECTOR} can never enable the model
     * evaluator here: the role is ignored with a warning and the attempt is pinned
     * {@code INTERNAL}. The start still succeeds instead of rejecting the student for a role the
     * challenge cannot honour.
     * @param attempt new inline attempt
     * @param aiRoles requested role names, or {@code null} when the caller sends no override
     * @return persisted attempt with its immutable evaluator
     */
    @Transactional
    public AttemptEntity persistNewInlineAttempt(AttemptEntity attempt, List<String> aiRoles) {
        if (attempt == null || !attempt.isNew() || !attempt.answersInDatabase()) {
            throw new IllegalStateException("Only a new inline attempt can capture its evaluator");
        }
        if (requestsCorrector(aiRoles)) {
            LOG.warn("CORRECTOR role ignored for challengeId={} attemptId={}: inline attempts are graded internally",
                    attempt.getPracticalChallenge().getId(), attempt.getId());
        }
        attempt.pinGradingEvaluator(GradingEvaluator.INTERNAL);
        return attempts.saveAndFlush(attempt);
    }

    private static GradingEvaluator configuredEvaluator(PracticalChallengeEntity challenge) {
        return challenge.getGradingEvaluator() == null ? GradingEvaluator.INTERNAL : challenge.getGradingEvaluator();
    }

    private void pinLegacyLlmConfiguration(AttemptEntity attempt, PracticalChallengeEntity challenge) {
        requireRepositoryProgramming(challenge);
        if (challenge.getLlmGradingVersionId() == null) {
            throw new IllegalStateException("LLM grading requires configured rubric content");
        }
        GradingRubricVersion selected = promptReviews.requireApproved(challenge.getId(),
                challenge.getLlmGradingVersionId());
        attempt.pinLlmGradingVersion(selected.versionId());
        captureRequirements(attempt, challenge);
    }

    /**
     * Resolves the {@code CORRECTOR} role against the legacy rubric selection.
     * @param challenge locked owning challenge
     * @param attemptId attempt being inserted, used only in the warning
     * @return {@code LLM} only when the exact selected rubric and its prompt are approved
     */
    private GradingEvaluator correctorEvaluator(PracticalChallengeEntity challenge, String attemptId) {
        if (challenge.getLlmGradingVersionId() == null) {
            LOG.warn("CORRECTOR role ignored for challengeId={} attemptId={}: rubric is not configured",
                    challenge.getId(), attemptId);
            return GradingEvaluator.INTERNAL;
        }
        try {
            promptReviews.requireApproved(challenge.getId(), challenge.getLlmGradingVersionId());
            return GradingEvaluator.LLM;
        } catch (GradingPromptApprovalException notApproved) {
            LOG.warn("CORRECTOR role ignored for challengeId={} attemptId={}: prompt is not approved",
                    challenge.getId(), attemptId);
            return GradingEvaluator.INTERNAL;
        }
    }

    /**
     * Tells whether the requested role list asks for the model corrector. Unknown names are ignored.
     * @param aiRoles requested roles, may be {@code null}
     * @return true when a case-insensitive {@code CORRECTOR} is present
     */
    private static boolean requestsCorrector(List<String> aiRoles) {
        return aiRoles != null && aiRoles.stream().filter(java.util.Objects::nonNull)
                .map(String::trim).anyMatch("CORRECTOR"::equalsIgnoreCase);
    }

    /**
     * Pins an attempt to the active canonical plan instead of the legacy rubric selection.
     *
     * <p>The durable {@code plan_owned} marker and the evaluator travel in the attempt insert, so the
     * Flyway catalog invariant accepts a model attempt without the legacy rubric. The original plan
     * pin references that row, so it is written right after the flush and inside the same
     * transaction: a pin that cannot be written rolls the attempt back instead of leaving a
     * half-owned row.
     * @param attempt new plan-owned attempt
     * @param challenge locked owning challenge with an active plan
     * @param planVersionId active plan version about to be pinned
     * @return persisted attempt with its original plan ownership
     * @throws GradingPromptApprovalException when an AI criterion of the plan no longer has an approved prompt
     */
    private AttemptEntity persistPlanAttempt(AttemptEntity attempt, PracticalChallengeEntity challenge,
                                             UUID planVersionId) {
        requireRepositoryProgramming(challenge);
        // Activation approved the prompts once; a template or content change can make that stale
        // afterwards, and a new attempt must fail closed exactly like the legacy branch does.
        if (!planApprovals.pendingItemIds(challenge.getId(), planVersionId).isEmpty()) {
            throw new GradingPromptApprovalException(
                    "The active grading plan has AI criteria whose current prompt requires creator approval before starting attempts");
        }
        captureRequirements(attempt, challenge);
        attempt.pinPlanGradingEvaluator(GradingEvaluator.LLM);
        AttemptEntity saved = attempts.saveAndFlush(attempt);
        plans.pin(saved);
        return saved;
    }

    /**
     * Snapshots the requirements at attempt start for the LLM evaluator only.
     *
     * <p>It runs in the insertion transaction, where the challenge graph is already loaded,
     * so it never touches the internal freeze path. Only a challenge without a resolvable
     * language leaves the snapshot empty and the evaluator fails closed later: a challenge
     * without a statement still freezes its language, with the text empty, because the
     * grading plan and the inference compare the frozen language and would otherwise refuse
     * the attempt.
     * @param attempt new LLM attempt
     * @param challenge locked owning challenge
     */
    private static void captureRequirements(AttemptEntity attempt, PracticalChallengeEntity challenge) {
        if (attempt.getSubmissionDatetime() != null) {
            return;
        }
        var type = challenge.getChallengeType();
        String language = type == null || type.getProfile() == null || type.getProfile().getLanguage() == null
                ? null : type.getProfile().getLanguage().getName();
        if (language == null || language.isBlank()) {
            return;
        }
        attempt.freezeRequirements(challenge.getStatement(), language);
    }

    /**
     * Loads only an attempt's original evaluator, never the challenge's current selection.
     * @param attemptId attempt being evaluated or retried
     * @return pinned evaluator
     */
    @Transactional(readOnly = true)
    public GradingEvaluator evaluatorForAttempt(String attemptId) {
        AttemptEntity attempt = attempts.findByIdWithChallenge(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        return attempt.getGradingEvaluator() == null ? GradingEvaluator.INTERNAL : attempt.getGradingEvaluator();
    }

    /**
     * Loads only an attempt's original selection, never the current authoring selection.
     * @param attemptId attempt being evaluated or retried
     * @return original snapshot, or empty if no LLM rubric was selected when it started
     */
    @Transactional(readOnly = true)
    public Optional<GradingRubricVersion> forAttempt(String attemptId) {
        AttemptEntity attempt = attempts.findByIdWithChallenge(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        UUID selected = attempt.getLlmGradingVersionId();
        return selected == null ? Optional.empty() : Optional.of(ownedVersion(selected, attempt.getPracticalChallenge().getId()));
    }

    /**
     * Reads current authoring content without selecting defaults or creating a version.
     * Internal operation: callers must authorize challenge visibility before returning any projection.
     * @param challengeId authorized challenge
     * @return selected content, empty when unconfigured
     */
    @Transactional(readOnly = true)
    public Optional<GradingRubricVersion> currentForChallenge(String challengeId) {
        PracticalChallengeEntity challenge = challenges.findById(challengeId)
                .orElseThrow(() -> new PracticalChallengeNotFoundException(challengeId));
        requireRepositoryProgramming(challenge);
        return challenge.getLlmGradingVersionId() == null ? Optional.empty()
                : Optional.of(ownedVersion(challenge.getLlmGradingVersionId(), challengeId));
    }

    /**
     * Resolves immutable internal configuration; caller must authorize access before exposing any projection.
     * @param versionId exact stored identity
     * @return original snapshot
     */
    @Transactional(readOnly = true)
    public GradingRubricVersion find(UUID versionId) {
        return snapshot(versions.findById(versionId)
                .orElseThrow(() -> new IllegalStateException("The pinned LLM grading version is unavailable")));
    }

    private GradingRubricVersion ownedVersion(UUID versionId, String challengeId) {
        GradingRubricVersion version = find(versionId);
        if (!version.challengeId().equals(challengeId)) {
            throw new IllegalStateException("The pinned LLM grading version belongs to another challenge");
        }
        return version;
    }

    private PracticalChallengeEntity lockedChallenge(String challengeId) {
        var challenge = challenges.findByIdForReferenceUpdate(challengeId)
                .orElseThrow(() -> missingChallenge(challengeId));
        // A caller may have loaded this row before a concurrent edit committed.
        // Locking a managed entity does not replace its first-level cached fields.
        entityManager.refresh(challenge);
        return challenge;
    }

    private RuntimeException missingChallenge(String challengeId) {
        var missing = new PracticalChallengeNotFoundException(challengeId);
        return organizationAccess == null ? missing : organizationAccess.missingResource(missing);
    }

    private static GradingRubricVersion snapshot(LlmGradingVersionEntity entity) {
        return new GradingRubricVersion(entity.getId(), entity.getPracticalChallengeId(), entity.getVersion(),
                entity.getPromptTemplateVersion(), JSON.readValue(entity.getRubricContent(), GradingRubric.class));
    }

    private static boolean sameContent(GradingRubric first, GradingRubric second) {
        if (!first.instructionSections().equals(second.instructionSections()) || first.criteria().size() != second.criteria().size()) {
            return false;
        }
        for (int index = 0; index < first.criteria().size(); index++) {
            var left = first.criteria().get(index);
            var right = second.criteria().get(index);
            if (!left.id().equals(right.id()) || !left.label().equals(right.label())
                    || !left.description().equals(right.description()) || left.weight().compareTo(right.weight()) != 0) {
                return false;
            }
        }
        return true;
    }

    private static void requireRepositoryProgramming(PracticalChallengeEntity challenge) {
        ChallengeType type = challenge.getChallengeType() == null ? null
                : PracticalChallengeCatalog.typeOfId(challenge.getChallengeType().getId()).orElse(null);
        if (type == null || type.isInline() || type == ChallengeType.SOKOBAN_CODE_GATES
                || type == ChallengeType.ARCHITECTURE_AND_MICROSERVICES_MODELING) {
            throw new InvalidEvaluationRubricException("LLM grading rubrics require a repository programming challenge");
        }
    }

    private static String promptTemplateFor(PracticalChallengeEntity challenge) {
        ChallengeType type = challenge.getChallengeType() == null ? null
                : PracticalChallengeCatalog.typeOfId(challenge.getChallengeType().getId()).orElse(null);
        return type == ChallengeType.REFACTORING
                ? GradingPromptRenderer.REFACTORING_TEMPLATE
                : DefaultGradingRubric.PROMPT_TEMPLATE_VERSION;
    }
}
