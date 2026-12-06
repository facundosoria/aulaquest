package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;

/**
 * Single place that decides who is the creator of a challenge, and so who
 * may see the reference to the repository that holds its content.
 */
public final class ChallengeOwnership {

    private ChallengeOwnership() {
    }

    /**
     * Tells whether a caller created a challenge. A challenge without a
     * creator has no owner, and a missing caller is never the creator.
     * @param challenge the challenge
     * @param callerId the id of the caller, may be {@code null}
     * @return whether the caller is the creator
     */
    public static boolean isCreator(PracticalChallengeEntity challenge, String callerId) {
        String ownerId = challenge.getUserCreatorId();
        return ownerId != null && ownerId.equals(callerId);
    }
}
