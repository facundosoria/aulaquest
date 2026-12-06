package ar.edu.utn.frc.tup.p4.reporting.services;

import java.util.Set;

/**
 * Rules on the T03 challenge type (NORMAL, LIVES or LLM) shared by the report
 * engine and the read model projector, so both count the same challenges.
 * A missing type, as in the formats before 2026-10-04, counts as NORMAL.
 */
public final class ChallengeTypes {

    /** Life recovery challenge (PRD RF-REC-04): it gives a life back, not progress. */
    public static final String LIFE_RECOVERY = "LIVES";

    /**
     * Types without a limit of attempts (PRD RF-DES-07 for LLM, RF-REC-04
     * for LIVES): they can never fail, so they stay out of the rates.
     */
    private static final Set<String> UNLIMITED = Set.of(LIFE_RECOVERY, "LLM");

    /** Static rules only: it must not be instantiated. */
    private ChallengeTypes() {
    }

    /**
     * Tells whether a challenge type has no limit of attempts.
     *
     * @param challengeType the type in upper case, or null when unknown
     * @return true for LIVES and LLM
     */
    public static boolean isUnlimited(String challengeType) {
        return challengeType != null && UNLIMITED.contains(challengeType);
    }

    /**
     * Tells whether a challenge type is the life recovery one.
     *
     * @param challengeType the type in upper case, or null when unknown
     * @return true for LIVES
     */
    public static boolean isLifeRecovery(String challengeType) {
        return LIFE_RECOVERY.equals(challengeType);
    }
}
