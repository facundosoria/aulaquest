package ar.edu.utn.frc.tup.p4.composition.application;

/**
 * Tells, per challenge, whether an attempt was graded with a tests commit. Retest compares the current tests commit
 * of the challenge with the commit the first dispatch pinned, so a challenge with an attempt pinned to the current
 * one would look outdated if that commit moved.
 */
@FunctionalInterface
@SuppressWarnings("PMD.CommentSize")
public interface CompositionTestsPins {

    /**
     * Reports whether any attempt of the challenge was pinned to a tests commit.
     * @param challengeId the challenge
     * @param testsSha the exact tests commit
     * @return true when at least one attempt of the challenge was graded with that commit
     */
    boolean anyAttemptPinnedTo(String challengeId, String testsSha);
}
