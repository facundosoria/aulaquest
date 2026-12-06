package ar.edu.utn.frc.tup.p4.engine.rubric;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;

/**
 * Selects an evaluator for a new attempt only. Does not authorize callers or resolve course permissions.
 * Production insertion must persist this decision atomically before dispatching provisioning.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class RepositoryGradingSelectionPolicy {

    /**
     * Chooses internal grading for courses explicitly without AI, never for an unknown permission.
     * Rubric presence alone does not enable LLM grading. Existing attempts must reuse their recorded selection.
     * @param attemptId new attempt identity
     * @param challengeId owning challenge
     * @param type authoritative challenge type
     * @param requested explicitly configured evaluator
     * @param permission current authoritative course permission, not a client-supplied boolean
     * @param rubric current immutable content captured under the challenge insertion lock
     * @return complete selection to persist, without invoking either evaluator
     */
    public RepositoryGradingSelection select(String attemptId, String challengeId, ChallengeType type,
            RepositoryGradingSelection.Mode requested, AiPermission permission, GradingRubricVersion rubric) {
        if (type == null || type.isInline() || type == ChallengeType.SOKOBAN_CODE_GATES
                || type == ChallengeType.ARCHITECTURE_AND_MICROSERVICES_MODELING) {
            throw new IllegalArgumentException("Repository grading requires a repository programming challenge");
        }
        if (requested == null) {
            throw new IllegalArgumentException("An explicit evaluator selection is required");
        }
        if (requested == RepositoryGradingSelection.Mode.INTERNAL) {
            return new RepositoryGradingSelection(attemptId, challengeId,
                    RepositoryGradingSelection.Mode.INTERNAL, null);
        }
        if (permission == null || permission == AiPermission.UNAVAILABLE) {
            throw new IllegalStateException("The course AI permission must be resolved before selecting LLM grading");
        }
        return permission == AiPermission.DISABLED
                ? new RepositoryGradingSelection(attemptId, challengeId, RepositoryGradingSelection.Mode.INTERNAL, null)
                : new RepositoryGradingSelection(attemptId, challengeId, RepositoryGradingSelection.Mode.LLM, rubric);
    }

    /** Unknown permission is operational unavailability, never an implicit denial or grant. */
    public enum AiPermission {
        /** Course authoritatively permits AI. */
        ENABLED,
        /** Course authoritatively forbids AI. */
        DISABLED,
        /** No authoritative answer is available. */
        UNAVAILABLE
    }
}
