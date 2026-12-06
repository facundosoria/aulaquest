package ar.edu.utn.frc.tup.p4.community.cohorts.services;

import java.util.UUID;
import java.util.Optional;

/**
 * Consulta la pertenencia de un usuario a una cohorte.
 */
public interface CohortMembershipPort {

    /**
     * Obtiene el rol efectivo del usuario dentro de la cohorte.
     *
     * @param cohortId identificador de la cohorte
     * @param userId identificador del usuario
     * @return rol vigente o vacio cuando no pertenece o la consulta falla
     */
    Optional<String> findRole(UUID cohortId, UUID userId);

    /**
     * Invalida la entrada de caché de membresía para la cohorte y usuario dados.
     *
     * @param cohortId identificador de la cohorte
     * @param userId identificador del usuario
     */
    void invalidateMembership(UUID cohortId, UUID userId);

    /**
     * Invalidates one organization's cached membership for the cohort and user.
     * @param cohortId cohort identifier
     * @param userId user identifier
     * @param organizationId trusted owner organization from the event
     */
    default void invalidateMembership(final UUID cohortId, final UUID userId, final UUID organizationId) {
        invalidateMembership(cohortId, userId);
    }
}
