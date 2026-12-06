package ar.edu.utn.frc.tup.p4.models;

import ar.edu.utn.frc.tup.p4.models.enums.CohortStatus;
import ar.edu.utn.frc.tup.p4.models.enums.CourseMembership;
import ar.edu.utn.frc.tup.p4.models.enums.MembershipRole;

import java.util.Optional;

/**
 * What Cursos reports about a user in a cohort (US-7343 T03), already
 * parsed from the wire.
 *
 * <p>An absent ({@code null}) {@code cohortStatus} means the cohort is
 * missing or its status is unknown; an absent {@code role} means "not a
 * member". Both read as "no" for every question Mercado asks: no access
 * and not active.</p>
 *
 * @param cohortStatus status of the cohort, {@code null} when missing or
 *                     unknown
 * @param role         role of the user, {@code null} when not a member
 * @param canRead      read flag of the reply
 * @param canWrite     write flag of the reply, {@code null} when absent;
 *                     it may only narrow the access the role gives
 */
public record CohortMembership(CohortStatus cohortStatus, MembershipRole role, boolean canRead,
                               Boolean canWrite) {

    /**
     * The answer that grants nothing.
     */
    private static final CohortMembership NONE = new CohortMembership(null, null, false, false);

    /**
     * Returns the answer that grants nothing: no status, no role.
     *
     * @return the empty membership
     */
    public static CohortMembership none() {
        return NONE;
    }

    /**
     * Derives the access Mercado gives to this user.
     *
     * @return the effective membership, or empty when not a member
     */
    public Optional<CourseMembership> access() {
        return Optional.ofNullable(role).map(known -> CourseMembership.of(known, canWrite));
    }

    /**
     * Tells whether the cohort is open (its status is {@code ACTIVE}).
     *
     * @return {@code true} only for an {@code ACTIVE} cohort
     */
    public boolean isCohortActive() {
        return cohortStatus == CohortStatus.ACTIVE;
    }
}
