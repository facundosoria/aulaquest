package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.IntegrityAnnulmentLiftEntity;

import java.util.Optional;
import java.util.UUID;

/** Levantamientos de anulaciones de integridad: sin operaciones de borrado fisico (HU20). */
public interface IntegrityAnnulmentLiftRepository extends NoDeleteRepository<IntegrityAnnulmentLiftEntity, UUID> {

    /**
     * El levantamiento de una resolucion ANNUL_*, si la rectificacion de nota la levanto y no se dio de baja.
     *
     * @param resolutionId la resolucion de integridad
     * @return el levantamiento, si existe
     */
    Optional<IntegrityAnnulmentLiftEntity> findByResolutionIdAndDeletedAtIsNull(UUID resolutionId);
}
