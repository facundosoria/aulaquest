package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

/**
 * The single rule for "this attempt is the caller's": the student id recorded
 * on the attempt equals the id the gateway gave the caller. Every check of
 * attempt ownership goes through here, so the rule cannot drift between them.
 */
public final class AttemptOwnership {

    private AttemptOwnership() {
    }

    /**
     * Tells whether a caller owns an attempt.
     * @param attempt the attempt
     * @param callerId the id of the caller, may be {@code null}
     * @return whether the caller is the student who owns the attempt
     */
    public static boolean isOwner(AttemptEntity attempt, String callerId) {
        String studentId = attempt.getStudentId();
        return studentId != null && studentId.equals(callerId);
    }
}
