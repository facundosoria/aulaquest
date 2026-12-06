package ar.edu.utn.frc.tup.p4.tutor.infrastructure;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Persistence access for ordered tutor transcripts.
 */
public interface TutorTranscriptRepository extends JpaRepository<TutorTranscriptMessageEntity, UUID> {

    /**
     * Reads all turns in contract order.
     * @param attemptId attempt identifier
     * @return ordered turns
     */
    List<TutorTranscriptMessageEntity> findAllByAttemptIdOrderByPositionAsc(String attemptId);

    /**
     * Checks whether any message was stored on or before the attempt closed.
     * @param attemptId attempt identifier
     * @param closedAt frozen submission timestamp
     * @return true when a message exists at the cutoff
     */
    boolean existsByAttemptIdAndCreatedAtLessThanEqual(String attemptId, Instant closedAt);

    /**
     * Finds the next free position of an attempt transcript.
     * @param attemptId attempt identifier
     * @return next zero-based position
     */
    @Query("select coalesce(max(m.position), -1) + 1 from TutorTranscriptMessageEntity m "
            + "where m.attempt.id = :attemptId")
    long nextPosition(@Param("attemptId") String attemptId);
}
