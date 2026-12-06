package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import java.util.Optional;

/**
 * Confirms a teaching assignment against the authoritative course source (T02,
 * TML-021, issue #76). Implementations are fail-closed: only a fully validated
 * active teaching membership is returned, and an outage is never a permission.
 */
public interface TeachingMembershipPort {

    /**
     * Confirms the teaching membership of a user in a course cohort.
     * @param courseCohortId the cohort retained by the attempt
     * @param userId the caller identity validated by the gateway
     * @return the confirmed membership, or empty when access must be denied
     */
    Optional<TeachingMembership> teachingMembershipOf(String courseCohortId, String userId);

    /**
     * A confirmed active teaching assignment.
     *
     * @param courseCohortId the cohort the source confirmed
     * @param userId the user the source confirmed
     * @param role the teaching role
     */
    record TeachingMembership(String courseCohortId, String userId, TeachingRole role) {
    }

    /** Teaching roles the course source can confirm (issue #76). */
    enum TeachingRole {
        /** Assigned professor. */
        PROFESSOR,
        /** Read-only teacher. */
        PROFESSOR_READ_ONLY,
        /** Coordinator; not an evidence reader in this increment. */
        GESTOR
    }
}
