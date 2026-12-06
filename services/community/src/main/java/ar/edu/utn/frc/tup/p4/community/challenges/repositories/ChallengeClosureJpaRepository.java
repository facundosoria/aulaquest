package ar.edu.utn.frc.tup.p4.community.challenges.repositories;

import ar.edu.utn.frc.tup.p4.community.challenges.entities.ChallengeClosureEntity;
import ar.edu.utn.frc.tup.p4.community.challenges.entities.ChallengeClosureId;
import java.time.Instant;
import java.util.Collection;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Repositorio Spring Data JPA para cierres de desafíos.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface ChallengeClosureJpaRepository
        extends JpaRepository<ChallengeClosureEntity, ChallengeClosureId> {

    /**
     * Comprueba si existe un cierre válido para usuario, desafío y cohorte.
     *
     * @param userId identificador del usuario
     * @param challengeId identificador del desafío
     * @param cohortId identificador de la cohorte
     * @param eventTypes lista de tipos de evento de origen válidos
     * @return true si existe al menos un registro coincidente
     */
    boolean existsByUserIdAndChallengeIdAndCohortIdAndSourceEventTypeIn(
            UUID userId,
            UUID challengeId,
            UUID cohortId,
            Collection<String> eventTypes);

    /**
     * Checks for a closure scoped to the persisted organization of the cohort.
     * @param userId user identifier
     * @param challengeId challenge identifier
     * @param cohortId cohort identifier
     * @param organizationId organization identifier
     * @param eventTypes valid source event types
     * @return true when a matching closure exists
     */
    boolean existsByUserIdAndChallengeIdAndCohortIdAndOrganizationIdAndSourceEventTypeIn(
            UUID userId,
            UUID challengeId,
            UUID cohortId,
            UUID organizationId,
            Collection<String> eventTypes);

    /**
     * Inserts an event closure idempotently within its organization.
     * @param userId user identifier
     * @param challengeId challenge identifier
     * @param cohortId cohort identifier
     * @param organizationId organization identifier
     * @param closedAt event timestamp
     * @param sourceEventType source event type
     * @return one if inserted, zero if the closure already exists
     */
    @Modifying
    @Transactional
    @Query(value = """
            INSERT INTO challenge_closures (user_id, challenge_id, cohort_id, organization_id,
                    closed_at, source_event_type)
            VALUES (:userId, :challengeId, :cohortId, :organizationId, :closedAt, :sourceEventType)
            ON CONFLICT (organization_id, user_id, challenge_id, cohort_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(
            @Param("userId") UUID userId,
            @Param("challengeId") UUID challengeId,
            @Param("cohortId") UUID cohortId,
            @Param("organizationId") UUID organizationId,
            @Param("closedAt") Instant closedAt,
            @Param("sourceEventType") String sourceEventType);
}
