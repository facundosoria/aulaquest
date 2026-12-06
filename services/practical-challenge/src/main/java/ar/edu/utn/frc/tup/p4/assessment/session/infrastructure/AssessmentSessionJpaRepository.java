package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionState;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence of the assessment sessions.
 */
public interface AssessmentSessionJpaRepository extends JpaRepository<AssessmentSessionEntity, UUID> {

    /**
     * Finds the active session of an attempt and locks its row, so a replacement,
     * a revocation and a renewal go one after the other.
     * @param attemptId the attempt
     * @return the active session, when there is one
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<AssessmentSessionEntity> findByActiveAttemptId(String attemptId);

    /**
     * Finds the active session of an attempt without acquiring a database lock.
     * @param attemptId the attempt
     * @return the active session, when there is one
     */
    @Query("select s from AssessmentSessionEntity s where s.activeAttemptId = :attemptId and s.state = 'ACTIVE'")
    Optional<AssessmentSessionEntity> findActiveByAttemptId(@Param("attemptId") String attemptId);

    /**
     * Gives the ids of the sessions silent since a moment.
     * @param state the state
     * @param liveness the connection state
     * @param threshold the latest last-signal time that counts
     * @return the ids
     */
    @Query("select s.id from AssessmentSessionEntity s where s.state = :state and s.liveness = :liveness "
            + "and s.lastSignalAt <= :threshold")
    List<UUID> findIdsSilentSince(@Param("state") SessionState state, @Param("liveness") SessionLiveness liveness,
            @Param("threshold") Instant threshold);

    /**
     * Gives the ids of the sessions in a state.
     * @param state the state
     * @return the ids
     */
    @Query("select s.id from AssessmentSessionEntity s where s.state = :state")
    List<UUID> findIdsByState(@Param("state") SessionState state);

    /**
     * Finds the newest session of an attempt, whatever its state: the one no other
     * session names as its previous one. It does not rely on clocks, which can tie.
     * @param attemptId the attempt
     * @return the newest session, when there is one
     */
    @Query("select s from AssessmentSessionEntity s where s.attemptId = :attemptId and not exists "
            + "(select n.id from AssessmentSessionEntity n where n.previousSessionId = s.id)")
    Optional<AssessmentSessionEntity> findNewestByAttemptId(@Param("attemptId") String attemptId);

    /**
     * Finds a session and locks its row until the end of the transaction, so a renewal
     * and any other change of the session go one after the other.
     * @param sessionId the session
     * @return the session, when it exists
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from AssessmentSessionEntity s where s.id = :sessionId")
    Optional<AssessmentSessionEntity> findByIdForUpdate(@Param("sessionId") UUID sessionId);
}
