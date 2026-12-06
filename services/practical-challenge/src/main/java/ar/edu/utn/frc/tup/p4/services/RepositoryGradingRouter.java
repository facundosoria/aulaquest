package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubricVersion;
import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingDispatchPolicy;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.TeacherCorrectionJpaRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * Routes a finished repository attempt to its pinned evaluator.
 *
 * <p>It only decides and prepares. The internal evaluator keeps its existing pipeline; an
 * LLM attempt reserves its immutable input and stops there, because dispatch belongs to the
 * transport orchestration. A teacher correction always wins, and no path falls back from one
 * evaluator to the other. Missing or oversized provenance waits for recovery instead of
 * becoming a student grade.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class RepositoryGradingRouter {

    /** Attempt identity and pinned configuration. */
    private final AttemptJpaRepository attempts;
    /** Original rubric snapshot. */
    private final LlmGradingVersionService versions;
    /** Durable reservation of the prepared input. */
    private final LlmGradingInferenceStore inferences;
    /** Existing teacher authority. */
    private final TeacherCorrectionJpaRepository teacherCorrections;
    /** Recovery scheduling for a reservation that is not dispatched yet. */
    private final LlmGradingRecoveryService recovery;
    /** Loads the authoritative input; absent readers fail closed. */
    private final ObjectProvider<GradingInputLoader> inputs;

    /**
     * Decides what happens with a finished attempt.
     * @param attemptId attempt whose execution finished
     * @param inferenceId caller-allocated identity used only when inference is prepared
     * @return the routing decision, never a published correction
     */
    @Transactional
    public Route route(String attemptId, UUID inferenceId) {
        AttemptEntity attempt = attempts.findByIdWithChallenge(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        if (evaluatorOf(attempt) == GradingEvaluator.INTERNAL) {
            return new Route(RepositoryGradingDispatchPolicy.Action.INTERNAL_EVALUATION, null);
        }
        if (teacherCorrections.existsByAttemptId(attemptId)) {
            recovery.cancelForTeacher(attemptId);
            return new Route(RepositoryGradingDispatchPolicy.Action.TEACHER_CORRECTED, null);
        }
        var loader = inputs.getIfAvailable();
        if (loader == null) {
            return new Route(RepositoryGradingDispatchPolicy.Action.WAIT_FOR_RECOVERY, null);
        }
        GradingInferenceRequest request;
        try {
            request = loader.load(attemptId, inferenceId);
        } catch (IllegalStateException missingProvenance) {
            return new Route(RepositoryGradingDispatchPolicy.Action.WAIT_FOR_RECOVERY, null);
        }
        var snapshot = inferences.reserve(request);
        return new Route(RepositoryGradingDispatchPolicy.Action.PREPARE_INFERENCE, snapshot);
    }

    /**
     * Reads the rubric pinned for an attempt, for orchestration that needs it explicitly.
     * @param attemptId attempt
     * @return pinned rubric, empty for an internal attempt
     */
    @Transactional(readOnly = true)
    public Optional<GradingRubricVersion> pinnedRubric(String attemptId) {
        return versions.forAttempt(attemptId);
    }

    private static GradingEvaluator evaluatorOf(AttemptEntity attempt) {
        return attempt.getGradingEvaluator() == null ? GradingEvaluator.INTERNAL : attempt.getGradingEvaluator();
    }

    /**
     * Routing result: the action and, only when preparing inference, the retained snapshot.
     * @param action next permitted action
     * @param snapshot retained private inference, null otherwise
     */
    public record Route(RepositoryGradingDispatchPolicy.Action action, LlmGradingInferenceStore.Snapshot snapshot) {
    }
}
