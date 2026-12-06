package ar.edu.utn.frc.tup.p4.community.challenges.repositories;

import ar.edu.utn.frc.tup.p4.community.challenges.entities.ChallengeReleaseEntity;
import ar.edu.utn.frc.tup.p4.community.challenges.entities.ChallengeReleaseId;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Spring Data repository of challenge releases (D18).
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface ChallengeReleaseJpaRepository
        extends JpaRepository<ChallengeReleaseEntity, ChallengeReleaseId> {

    /**
     * Tells whether the challenge is already released in the cohort.
     *
     * @param cohortId course cohort id
     * @param challengeId challenge id
     * @return true when the pair has a row
     */
    boolean existsByCohortIdAndChallengeId(UUID cohortId, UUID challengeId);

    /**
     * Records the release unless it is already recorded. Idempotent and safe under concurrent
     * evaluations: the second insert of the same pair does nothing.
     *
     * @param cohortId course cohort id
     * @param challengeId challenge id
     * @param releasedAt instant of the release
     * @return 1 when the row was inserted, 0 when the pair was already released
     */
    @Transactional
    @Modifying
    @Query(value = "INSERT INTO challenge_releases (cohort_id, challenge_id, released_at) "
            + "VALUES (:cohortId, :challengeId, :releasedAt) ON CONFLICT DO NOTHING",
            nativeQuery = true)
    int insertIfAbsent(@Param("cohortId") UUID cohortId,
            @Param("challengeId") UUID challengeId,
            @Param("releasedAt") Instant releasedAt);
}
