package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ChallengeHistoryEntity;
import java.util.List;
import java.util.UUID;

/** Historial del cuestionario: no expone operaciones de borrado. */
public interface ChallengeHistoryRepository extends NoDeleteRepository<ChallengeHistoryEntity, Long> {
    /**
     * Lee el historial en orden de escritura, sin perder versiones reemplazadas.
     * @param organizationId HU112: organizacion del desafio
     * @param challengeId desafio
     * @return eventos del cuestionario
     */
    List<ChallengeHistoryEntity> findByOrganizationIdAndChallengeIdOrderByIdAsc(UUID organizationId, UUID challengeId);
}
