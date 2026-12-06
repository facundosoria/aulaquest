package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.LlmGradingCriteriaResponse;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptResponse;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingEvaluatorResponse;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingRubricRequest;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingRubricResponse;
import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Optional;

/** Authorized authoring and public criteria projections; course-access calls run outside database transactions. */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class LlmGradingRubricService {

    /** Exact content versions and transactional authoring. */
    private final LlmGradingVersionService versions;

    /** Existing challenge visibility is reused rather than inventing a second access policy. */
    private final PracticalChallengeService challenges;

    /** Loads the attempt identity and retained cohort before authorizing a pinned read. */
    private final AttemptJpaRepository attempts;

    /** Shared ownership and teaching-assignment checks for attempt reads. */
    private final AttemptReadAccessPolicy access;

    /** Explicitly separates teacher and student wire shapes. */
    private final LlmGradingRubricMapper mapper;

    /**
     * Reads a private preview for the creator only.
     * @param challengeId owning challenge
     * @param callerId authenticated professor
     * @return current prompt, empty when no rubric is configured
     */
    public Optional<LlmGradingPromptResponse> prompt(String challengeId, String callerId) {
        return versions.prompt(challengeId, callerId);
    }

    /**
     * Acknowledges an exact preview without implicitly activating LLM grading.
     * @param challengeId owning challenge
     * @param callerId authenticated creator
     * @param request reviewed version and hash
     * @return recorded acknowledgement
     */
    public LlmGradingPromptResponse approvePrompt(String challengeId, String callerId, LlmGradingPromptApprovalRequest request) {
        return versions.approvePrompt(challengeId, callerId, request);
    }

    /**
     * Reads full configuration only after creator-level challenge authorization.
     * @param challengeId owning challenge
     * @param callerId authenticated professor
     * @return selected content, empty when not yet configured
     */
    public Optional<LlmGradingRubricResponse> authoring(String challengeId, String callerId) {
        challenges.authorizeRead(challengeId, callerId, false);
        return versions.currentForChallenge(challengeId).map(mapper::authoring);
    }

    /**
     * Saves validated content; the version service also enforces creator ownership under its write lock.
     * @param challengeId owning challenge
     * @param callerId authenticated professor
     * @param request complete edited content
     * @return immutable selected configuration
     */
    public LlmGradingRubricResponse select(String challengeId, String callerId, LlmGradingRubricRequest request) {
        return mapper.authoring(versions.select(challengeId, callerId, mapper.toDomain(request)));
    }

    /**
     * Reads the evaluator configured for new attempts, without resolving course permission.
     * @param challengeId owning challenge
     * @param callerId authenticated reader
     * @return configured evaluator
     */
    public LlmGradingEvaluatorResponse evaluator(String challengeId, String callerId) {
        challenges.authorizeRead(challengeId, callerId, false);
        return new LlmGradingEvaluatorResponse(challengeId, versions.currentEvaluator(challengeId));
    }

    /**
     * Selects the evaluator new attempts will pin; creator only and never activated by rubric content.
     * @param challengeId owning challenge
     * @param callerId authenticated professor
     * @param evaluator explicitly selected evaluator
     * @return effective selection
     */
    public LlmGradingEvaluatorResponse selectEvaluator(String challengeId, String callerId, GradingEvaluator evaluator) {
        versions.selectEvaluator(challengeId, callerId, evaluator);
        return new LlmGradingEvaluatorResponse(challengeId, versions.currentEvaluator(challengeId));
    }

    /**
     * Reads expectations before an attempt starts under the existing challenge visibility policy.
     * @param challengeId owning challenge
     * @param callerId authenticated caller
     * @param student whether the caller is student-only
     * @return criteria without private guidance, empty if no configuration was selected
     */
    public Optional<LlmGradingCriteriaResponse> criteria(String challengeId, String callerId, boolean student) {
        challenges.authorizeRead(challengeId, callerId, student);
        return versions.currentForChallenge(challengeId).map(mapper::criteria);
    }

    /**
     * Reads the expectations fixed for an already-started attempt, never the latest authoring selection.
     * @param attemptId existing attempt
     * @param callerId authenticated student or professor
     * @param student whether the caller is restricted to their own attempts
     * @return original public criteria, empty for attempts created without an LLM rubric
     */
    public Optional<LlmGradingCriteriaResponse> attemptCriteria(String attemptId, String callerId, boolean student) {
        var attempt = attempts.findByIdWithChallenge(attemptId).orElseThrow(() -> new AttemptNotFoundException(attemptId));
        access.authorize(attempt, callerId, student, false, AttemptReadAccessPolicy.NonOwnerAnswer.NOT_FOUND);
        return versions.forAttempt(attemptId).map(mapper::criteria);
    }
}
