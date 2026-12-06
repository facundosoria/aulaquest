package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;

/**
 * How closing an attempt of the IDE tutorial differs from any other: it always closes approved, never waits for a
 * person or for the AI, and never earns anything, whatever the student handed in and however the attempt was opened.
 */
@SuppressWarnings("PMD.CommentSize")
final class IdeTutorialClosing {

    private IdeTutorialClosing() {
    }

    /**
     * The verdict to store: the tutorial does not depend on the threshold nor on what the student handed in.
     * @param challenge challenge of the attempt
     * @param graded verdict computed from the callback
     * @return PASSED for the tutorial, the computed verdict otherwise
     */
    static AcademicResultStatus verdict(ChallengeEntity challenge, AcademicResultStatus graded) {
        return challenge.isIdeTutorial() ? AcademicResultStatus.PASSED : graded;
    }

    /**
     * Whether the attempt goes to manual grading: never for the tutorial.
     * @param compilationFailure whether the callback is a compilation failure
     * @param challenge challenge of the attempt
     * @param gradingMode grading mode of the pinned version
     * @return true when a person must grade it
     */
    static boolean needsManualGrading(boolean compilationFailure, ChallengeEntity challenge,
            GradingMode gradingMode) {
        return !challenge.isIdeTutorial()
                && AttemptCallbackPolicy.needsManualGrading(compilationFailure, challenge, gradingMode);
    }

    /**
     * Whether the closing can be deferred for the AI: never for the tutorial.
     * @param challenge challenge of the attempt
     * @param aiInput resolved AI input
     * @param tutorEnabled whether tutor AI evaluation is enabled for the attempt
     * @param tutorWaitEnabled whether the unannounced tutor wait is configured
     * @return true when the closing waits for the AI
     */
    static boolean waitsForAi(ChallengeEntity challenge, AttemptRewardFinalizer.AiInput aiInput,
            boolean tutorEnabled, boolean tutorWaitEnabled) {
        return !challenge.isIdeTutorial()
                && AttemptCallbackPolicy.awaitsAiInput(aiInput, tutorEnabled, tutorWaitEnabled);
    }

    /**
     * Marks the attempt as earning nothing when the challenge is the tutorial.
     * @param challenge challenge of the attempt
     * @param attempt attempt being closed
     */
    static void suppressRewards(ChallengeEntity challenge, AttemptEntity attempt) {
        if (challenge.isIdeTutorial()) {
            attempt.setRewardsSuppressed(true);
        }
    }
}
