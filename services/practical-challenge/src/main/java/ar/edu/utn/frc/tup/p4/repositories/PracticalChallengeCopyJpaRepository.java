package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeCopyEntity;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

/** Durable records of practical challenge copies, keyed by the destination challenge. */
@SuppressWarnings("PMD.CommentSize")
public interface PracticalChallengeCopyJpaRepository extends JpaRepository<PracticalChallengeCopyEntity, String> {

    /**
     * Locks one copy record so a replay and a retry cannot start the same
     * destination twice.
     * @param destinationChallengeId the destination challenge
     * @return the locked copy, if present
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from PracticalChallengeCopyEntity c where c.destinationChallengeId = :destinationChallengeId")
    Optional<PracticalChallengeCopyEntity> findForUpdate(
            @Param("destinationChallengeId") String destinationChallengeId);
}
