package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackLanguageResolver;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubricVersion;
import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelection;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingExecutionEvidenceReader;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceSourcePolicy;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPromptRenderer;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingSourceReader;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringGrading;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Builds the authoritative grading input of a frozen attempt.
 *
 * <p>Every value comes from an immutable or trusted source: the pinned evaluator and
 * rubric version, the frozen commit and requirement snapshot stored with the delivery,
 * the bounded submission reader and the stored execution facts. Nothing is taken from
 * current authoring content, the workspace head or the model. Missing provenance fails
 * closed instead of being reconstructed.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.PreserveStackTrace"})
public class GradingInputLoader {

    /** Same strict prompt policy the reservation retains, used here only to measure the prompt. */
    private static final GradingPromptRenderer RENDERER = new GradingPromptRenderer();

    /** Attempt identity, frozen delivery and pinned configuration. */
    private final AttemptJpaRepository attempts;
    /** Original rubric snapshot; never the current authoring selection. */
    private final LlmGradingVersionService versions;
    /** Reads the frozen source with the existing bounded, secret-excluding policy. */
    private final ObjectProvider<GradingSourceReader> sources;
    /** Trusted sandbox facts; absent until the execution adapter is wired. */
    private final ObjectProvider<GradingExecutionEvidenceReader> evidence;
    /** Deterministic refactoring evidence stored by the internal correction, never current authoring data. */
    private final EngineCorrectionJpaRepository corrections;
    /** What the evaluator is shown and how large its prompt may be: never lockfiles or generated output. */
    private final GradingInferenceSourcePolicy sourcePolicy;

    /**
     * Loads the complete input of one inference.
     * @param attemptId attempt to grade
     * @param inferenceId caller-allocated inference identity
     * @return prepared input ready for durable reservation
     * @throws IllegalStateException when required provenance is missing
     * @throws ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInputTooLargeException when the prompt exceeds
     *         the configured maximum
     */
    @Transactional(readOnly = true)
    public GradingInferenceRequest load(String attemptId, UUID inferenceId) {
        return load(attemptId, inferenceId, null, null);
    }

    /**
     * Loads the complete input of one item-owned operation of a canonical plan.
     *
     * <p>Only the rubric differs from the attempt-wide legacy path: a plan owns one approved
     * projection per criterion, so the caller supplies the immutable rubric of that item instead of
     * the challenge-wide selection. Every other value still comes from the same frozen sources.
     * @param attemptId attempt to grade
     * @param inferenceId original item operation identity
     * @param itemRubric immutable rubric of the approved plan projection
     * @return prepared input ready for durable reservation
     * @throws IllegalStateException when required provenance is missing
     */
    @Transactional(readOnly = true)
    public GradingInferenceRequest loadForItem(String attemptId, UUID inferenceId, GradingRubricVersion itemRubric) {
        if (itemRubric == null) {
            throw new IllegalArgumentException("An item operation requires the rubric of its plan projection");
        }
        return load(attemptId, inferenceId, itemRubric, null);
    }

    /**
     * Loads the input of one item operation of a retest run, scored against the sandbox facts of the
     * re-correction instead of the ones stored for the original submission. The frozen files, the statement and
     * the rubric are the same ones: only the facts the tests produced can differ.
     * @param attemptId attempt to grade
     * @param inferenceId item operation identity of the retest run
     * @param itemRubric immutable rubric of the approved plan projection
     * @param facts the aggregate facts of the re-correction
     * @return prepared input ready for durable reservation
     * @throws IllegalStateException when required provenance is missing
     */
    @Transactional(readOnly = true)
    public GradingInferenceRequest loadForRetestItem(String attemptId, UUID inferenceId,
            GradingRubricVersion itemRubric, GradingInferenceRequest.ExecutionEvidence facts) {
        if (itemRubric == null || facts == null) {
            throw new IllegalArgumentException("A retest operation requires its rubric and its sandbox facts");
        }
        return load(attemptId, inferenceId, itemRubric, facts);
    }

    private GradingInferenceRequest load(String attemptId, UUID inferenceId, GradingRubricVersion itemRubric,
            GradingInferenceRequest.ExecutionEvidence retestFacts) {
        if (inferenceId == null) {
            throw new IllegalArgumentException("An inference identity is required");
        }
        AttemptEntity attempt = attempts.findByIdWithChallenge(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        if (attempt.getGradingEvaluator() != GradingEvaluator.LLM) {
            throw new IllegalStateException("The attempt is not pinned to the LLM evaluator");
        }
        if (attempt.getSubmittedSha() == null || attempt.getSubmissionDatetime() == null) {
            throw new IllegalStateException("The attempt has no frozen delivery");
        }
        if (attempt.getFrozenStatement() == null || attempt.getFrozenLanguage() == null) {
            throw new IllegalStateException("The attempt has no frozen requirements snapshot");
        }
        GradingRubricVersion rubric = itemRubric == null ? versions.forAttempt(attemptId)
                .orElseThrow(() -> new IllegalStateException("The attempt has no pinned rubric")) : itemRubric;
        if (!rubric.challengeId().equals(attempt.getPracticalChallenge().getId())) {
            throw new IllegalStateException("The pinned rubric belongs to another challenge");
        }
        var sourceReader = sources.getIfAvailable();
        if (sourceReader == null) {
            throw new IllegalStateException("The grading input readers are not configured");
        }
        var files = sourcePolicy.select(sourceReader.read(attemptId, attempt.getSubmittedSha()),
                attempt.getFrozenStatement());
        ProgrammingLanguage language = language(attempt.getFrozenLanguage());
        var submission = new GradingInferenceRequest.Submission(attempt.getId(),
                attempt.getPracticalChallenge().getId(), attempt.getCourseCohortId(), attempt.getSubmittedSha(),
                language, attempt.getFrozenStatement(), files);
        var selection = new RepositoryGradingSelection(attempt.getId(), attempt.getPracticalChallenge().getId(),
                RepositoryGradingSelection.Mode.LLM, rubric);
        String feedbackLanguage = FeedbackLanguageResolver.effectiveForGeneration(
                GradingPromptRenderer.withScoringGuidance(rubric.promptTemplateVersion()),
                attempt.getFeedbackLanguage());
        var request = new GradingInferenceRequest(inferenceId, selection, submission,
                executionFacts(attemptId, retestFacts), refactoringEvidenceOf(attempt), feedbackLanguage);
        // An oversized prompt is refused here, before any reservation, instead of being sent or shortened.
        sourcePolicy.requireWithinBudget(RENDERER.render(request));
        return request;
    }

    /**
     * The facts the evaluator is shown: the ones of the re-correction for a retest run, otherwise the ones stored
     * for the submission.
     * @param attemptId the attempt
     * @param retestFacts the facts of the re-correction, or null for the original submission
     * @return the aggregate facts
     */
    private GradingInferenceRequest.ExecutionEvidence executionFacts(String attemptId,
            GradingInferenceRequest.ExecutionEvidence retestFacts) {
        if (retestFacts != null) {
            return retestFacts;
        }
        var evidenceReader = evidence.getIfAvailable();
        if (evidenceReader == null) {
            throw new IllegalStateException("The grading input readers are not configured");
        }
        return evidenceReader.read(attemptId);
    }

    private String refactoringEvidenceOf(AttemptEntity attempt) {
        if (!RefactoringGrading.isRefactoring(attempt.getPracticalChallenge())) {
            return null;
        }
        String stored = corrections
                .findFirstByAttemptIdAndEvidenceOnlyTrueOrderByCreationDatetimeDesc(attempt.getId())
                .map(EngineCorrectionEntity::getRefactoringEvidence)
                .orElse(null);
        if (stored == null || stored.isBlank()) {
            throw new IllegalStateException("The refactoring attempt has no deterministic evidence to grade");
        }
        return stored;
    }

    private static ProgrammingLanguage language(String token) {
        try {
            return ProgrammingLanguage.valueOf(token);
        } catch (IllegalArgumentException unsupported) {
            throw new IllegalStateException("The frozen language is not supported by the evaluator");
        }
    }
}
