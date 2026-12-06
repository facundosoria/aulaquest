package ar.edu.utn.frc.tup.p4.models;

import ar.edu.utn.frc.tup.p4.models.enums.CohortStatus;
import ar.edu.utn.frc.tup.p4.models.enums.MembershipRole;

/**
 * Test fixtures for creating {@link CohortMembership} instances (US-7362 T01).
 */
public final class CohortMembershipFixtures {

    private CohortMembershipFixtures() {
    }

    /**
     * Creates an active membership with default professor role and full access.
     *
     * @return active cohort membership
     */
    public static CohortMembership active() {
        return active(MembershipRole.PROFESSOR);
    }

    /**
     * Creates an active membership with the given role.
     *
     * @param role role reported by Cursos
     * @return active cohort membership with the given role
     */
    public static CohortMembership active(MembershipRole role) {
        return withStatus(CohortStatus.ACTIVE, role);
    }

    /**
     * Creates a membership with the given status and default professor role.
     *
     * @param status cohort status
     * @return cohort membership with the given status
     */
    public static CohortMembership withStatus(CohortStatus status) {
        return withStatus(status, MembershipRole.PROFESSOR);
    }

    /**
     * Creates a membership with the given status and role.
     *
     * @param status cohort status
     * @param role   role reported by Cursos
     * @return cohort membership with the given status and role
     */
    public static CohortMembership withStatus(CohortStatus status, MembershipRole role) {
        boolean canRead = role != null;
        Boolean canWrite = role == null ? null : (role == MembershipRole.PROFESSOR || role == MembershipRole.GESTOR);
        return new CohortMembership(status, role, canRead, canWrite);
    }

    /**
     * Creates a membership with {@code DRAFT} cohort status.
     *
     * @return draft cohort membership
     */
    public static CohortMembership draft() {
        return withStatus(CohortStatus.DRAFT);
    }

    /**
     * Creates a membership with {@code ARCHIVED} cohort status.
     *
     * @return archived cohort membership
     */
    public static CohortMembership archived() {
        return withStatus(CohortStatus.ARCHIVED);
    }

    /**
     * Returns an empty membership.
     *
     * @return empty cohort membership
     */
    public static CohortMembership none() {
        return CohortMembership.none();
    }
}
