package ar.edu.utn.frc.tup.p4.config;

import java.util.UUID;

/**
 * Confirms that a cohort named by a request body belongs to the caller's
 * organization. A body id is never a source of organization: the course
 * service must prove it before the id is stored.
 */
@FunctionalInterface
public interface CohortOwnershipPort {

    /**
     * Requires the cohort to exist inside the organization. A missing or
     * foreign cohort ends in the generic not found; an unreachable course
     * service ends in a transient failure, never in an assumed valid cohort.
     * @param courseCohortId cohort named by the request
     * @param organizationId organization of the authenticated caller
     */
    void requireOwnedBy(String courseCohortId, UUID organizationId);
}
