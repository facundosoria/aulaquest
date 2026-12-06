package ar.edu.utn.frc.tup.p4.sokoban.repositories;

import ar.edu.utn.frc.tup.p4.sokoban.entities.SokobanAttemptStateEntity;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

/**
 * Persistence of the per-student Sokoban state.
 */
@SuppressWarnings("PMD.CommentSize")
public interface SokobanAttemptStateRepository extends JpaRepository<SokobanAttemptStateEntity, UUID> {

    /**
     * Finds the state of a student for a challenge.
     * @param challengeId the challenge identifier
     * @param studentId the student identifier
     * @return the state, if the student started
     */
    Optional<SokobanAttemptStateEntity> findByChallengeIdAndStudentId(String challengeId, String studentId);

    /**
     * Finds the state taking a write lock, so that concurrent moves of the same student are serialized.
     * @param challengeId the challenge identifier
     * @param studentId the student identifier
     * @return the locked state, if the student started
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from SokobanAttemptStateEntity s where s.challengeId = :challengeId "
            + "and s.studentId = :studentId")
    Optional<SokobanAttemptStateEntity> findForUpdate(@Param("challengeId") String challengeId,
            @Param("studentId") String studentId);

    /**
     * Removes every state of a challenge, used when the level is replaced and the positions stop making sense.
     * @param challengeId the challenge identifier
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from SokobanAttemptStateEntity s where s.challengeId = :challengeId")
    void deleteByChallengeId(@Param("challengeId") String challengeId);
}
