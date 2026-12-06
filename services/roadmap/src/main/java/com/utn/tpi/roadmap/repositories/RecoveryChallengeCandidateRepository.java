package com.utn.tpi.roadmap.repositories;

import com.utn.tpi.roadmap.entities.RecoveryChallengeCandidateEntity;
import com.utn.tpi.roadmap.models.RecoveryCandidateStatus;
import com.utn.tpi.roadmap.models.RecoveryModality;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Desafíos del pool de recuperación de una sección.
 */
public interface RecoveryChallengeCandidateRepository
        extends JpaRepository<RecoveryChallengeCandidateEntity, UUID> {

    /**
     * Candidatos vigentes de una sección, sin los descartados.
     * @param sectionId sección
     * @param discarded estado a excluir
     * @return candidatos del más viejo al más nuevo
     */
    List<RecoveryChallengeCandidateEntity> findBySectionIdAndStatusNotOrderByCreatedAtAsc(
            UUID sectionId, RecoveryCandidateStatus discarded);

    /**
     * Candidato de un desafío en una sección; la restricción única lo garantiza.
     * @param sectionId sección
     * @param challengeId desafío
     * @return el candidato, si ya estaba registrado
     */
    Optional<RecoveryChallengeCandidateEntity> findBySectionIdAndChallengeId(UUID sectionId, UUID challengeId);

    /**
     * Candidatos de un job.
     * @param jobId job
     * @return candidatos del job
     */
    List<RecoveryChallengeCandidateEntity> findByJobIdOrderByCreatedAtAsc(UUID jobId);

    /**
     * Desafíos publicados de una modalidad que amplían la rotación de la sección.
     * @param sectionId sección
     * @param type modalidad
     * @return ids de desafío, sin ordenar
     */
    @Query("select c.challengeId from RecoveryChallengeCandidateEntity c "
            + "where c.sectionId = :sectionId and c.type = :type "
            + "and c.status = com.utn.tpi.roadmap.models.RecoveryCandidateStatus.PUBLISHED")
    List<UUID> findPublishedChallengeIds(@Param("sectionId") UUID sectionId,
                                         @Param("type") RecoveryModality type);
}
