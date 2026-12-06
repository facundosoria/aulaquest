package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.security.OrganizationScope;

import java.util.Optional;
import java.util.UUID;

/** Reads the calibration in force for a cohort from LLM Evaluation. */
public interface ActiveCalibrationClient {

    /**
     * Checks whether the cohort has an active calibration.
     * @param courseCohortId cohort to check
     * @param organizationId organization that owns the cohort
     * @return active calibration, or empty when none exists
     */
    Optional<ActiveCalibration> findActive(UUID courseCohortId, UUID organizationId);

    /** Uses the active request organization when no cohort row is available.
     * @param courseCohortId cohort to check
     * @return the active calibration, or empty when LLM reports 404
     */
    default Optional<ActiveCalibration> findActive(UUID courseCohortId) {
        return findActive(courseCohortId, OrganizationScope.current());
    }
}
