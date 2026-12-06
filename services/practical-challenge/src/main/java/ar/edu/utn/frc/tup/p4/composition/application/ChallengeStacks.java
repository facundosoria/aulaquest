package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner.Stack;

import java.util.Optional;

/**
 * The stack a challenge was created with, as stored on the challenge row.
 */
@FunctionalInterface
@SuppressWarnings("PMD.CommentSize")
public interface ChallengeStacks {

    /**
     * Finds the stack of a challenge.
     * @param challengeId the challenge id
     * @return the stack, empty when the challenge does not exist
     */
    Optional<ChallengeStack> of(String challengeId);

    /**
     * The stack and whether the draft was created by the composition-aware flow.
     * @param composed true when the challenge row carries a composition version; legacy rows never do
     * @param stack the language, frontend and declared function
     */
    record ChallengeStack(boolean composed, Stack stack) {
    }
}
