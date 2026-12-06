package ar.edu.utn.frc.tup.p4.assessment.review.infrastructure;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Review sessions and their one-time codes.
 */
public interface ReviewSessionJpaRepository extends JpaRepository<ReviewSessionEntity, UUID> {

    /**
     * Finds the live code of an attempt, if any.
     * @param attemptId the attempt
     * @return the live row
     */
    @Query("select r from ReviewSessionEntity r where r.liveAttemptId = :attemptId")
    Optional<ReviewSessionEntity> findLiveByAttemptId(@Param("attemptId") String attemptId);

    /**
     * Locks and finds a code by its digest, so an exchange consumes it exactly once.
     * @param codeHash the HMAC of the normalized code
     * @return the row
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from ReviewSessionEntity r where r.codeHash = :codeHash")
    Optional<ReviewSessionEntity> findByCodeHashForUpdate(@Param("codeHash") String codeHash);

    /**
     * Finds a code by its digest without locking, for the launch script check.
     * @param codeHash the HMAC of the normalized code
     * @return the row
     */
    Optional<ReviewSessionEntity> findByCodeHash(String codeHash);

    /**
     * Finds the session that owns a review token.
     * @param tokenHash the SHA-256 of the token
     * @return the row
     */
    Optional<ReviewSessionEntity> findByTokenHash(String tokenHash);

    /**
     * Finds the newest live token of an attempt and a teacher.
     * @param attemptId the attempt
     * @param teacherId the teacher
     * @param now moment used to discard expired tokens
     * @return the session, when one is still alive
     */
    Optional<ReviewSessionEntity> findFirstByAttemptIdAndTeacherIdAndTokenHashIsNotNullAndTokenExpiresAtAfterOrderByTokenExpiresAtDesc(
            String attemptId, String teacherId, Instant now);

    /**
     * Deletes the sessions created before a moment, for the retention sweep.
     * @param cutoff moments before this are removed
     * @return number of deleted rows
     */
    long deleteByCreatedAtBefore(Instant cutoff);
}
