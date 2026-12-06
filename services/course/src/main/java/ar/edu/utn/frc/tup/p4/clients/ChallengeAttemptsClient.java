package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.security.OrganizationScope;

import java.util.UUID;

/**
 * Consulta a Motor de Desafios los intentos abiertos de una cohorte, siempre
 * por el gateway con el scope attempts.open.read (tpi-engine-challenge#125).
 */
public interface ChallengeAttemptsClient {

    /**
     * Counts the cohort's open challenge attempts.
     * @param courseCohortId cohort to check
     * @param organizationId organization that owns the cohort
     * @return number of open attempts
     */
    long countOpenAttempts(UUID courseCohortId, UUID organizationId);

    /** Uses the active request organization when no cohort row is available.
     * @param courseCohortId cohort to check
     * @return the open attempt count
     */
    default long countOpenAttempts(UUID courseCohortId) {
        return countOpenAttempts(courseCohortId, OrganizationScope.current());
    }
}
