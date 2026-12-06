package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Provides the future persistence operations for challenge versions.
 */
public interface ChallengeVersionRepository
        extends JpaRepository<ChallengeVersionEntity, UUID> {

    /**
     * Busca la versión vigente de un desafío.
     *
     * @param challengeId desafío dueño de la versión
     * @param versionNumber número de la versión vigente
     *     ({@code challenge.currentVersion})
     * @return la versión, si existe
     */
    Optional<ChallengeVersionEntity> findByChallengeIdAndVersionNumber(UUID challengeId, Integer versionNumber);

    /**
     * Historial de versiones de un desafío, de la más nueva a la más vieja (G09-HU06).
     *
     * @param challengeId desafío
     * @return todas sus versiones
     */
    List<ChallengeVersionEntity> findByChallengeIdOrderByVersionNumberDesc(UUID challengeId);

    /**
     * Versión vigente de varios desafíos en una sola consulta (G09-HU13).
     *
     * @param challengeIds desafíos cuyas versiones vigentes se piden
     * @return la versión vigente de cada desafío, sin duplicados
     */
    @Query("""
            SELECT v FROM ChallengeVersionEntity v, ChallengeEntity c
            WHERE c.id = v.challengeId
              AND v.versionNumber = c.currentVersion
              AND c.currentVersion IS NOT NULL
              AND c.id IN :challengeIds
            """)
    List<ChallengeVersionEntity> findCurrentVersionsOf(@Param("challengeIds") List<UUID> challengeIds);
}
