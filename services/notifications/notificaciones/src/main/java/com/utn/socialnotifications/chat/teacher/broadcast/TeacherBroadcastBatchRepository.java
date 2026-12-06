package com.utn.socialnotifications.chat.teacher.broadcast;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Persistence for teacher broadcast idempotency rows.
 */
@Repository
public interface TeacherBroadcastBatchRepository extends JpaRepository<TeacherBroadcastBatch, UUID> {

    /**
     * Finds a batch of one teacher.
     *
     * @param teacherId teacher who sent it.
     * @param batchId client batch identifier.
     * @return the stored row, if any.
     */
    Optional<TeacherBroadcastBatch> findByTeacherIdAndBatchId(UUID teacherId, String batchId);

    /**
     * Drops expired rows so the table does not grow without bound.
     *
     * @param now current time.
     * @return how many rows were removed.
     */
    @Modifying
    @Query("DELETE FROM TeacherBroadcastBatch b WHERE b.expiresAt <= :now")
    int deleteExpired(@Param("now") Instant now);
}
