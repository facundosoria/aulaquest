package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.security.OrganizationScope;

import java.util.UUID;

/**
 * Consulta al evaluador (llm-service) las evaluaciones sin nota de una cohorte.
 * Siempre por el gateway, con el scope llm.evaluation.pending.read.
 */
public interface LlmPendingEvaluationsClient {

    /**
     * Counts closed attempts without a grade for the cohort.
     * @param courseCohortId cohort to check
     * @param organizationId organization that owns the cohort
     * @return pending evaluations and the oldest pending time
     */
    PendingEvaluations countPending(UUID courseCohortId, UUID organizationId);

    /** Uses the active request organization when no cohort row is available.
     * @param courseCohortId cohort to check
     * @return pending count and the oldest pending time
     */
    default PendingEvaluations countPending(UUID courseCohortId) {
        return countPending(courseCohortId, OrganizationScope.current());
    }
}
