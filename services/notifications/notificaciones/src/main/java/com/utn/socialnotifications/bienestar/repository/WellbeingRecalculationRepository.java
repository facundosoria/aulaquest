package com.utn.socialnotifications.bienestar.repository;

import com.utn.socialnotifications.bienestar.model.WellbeingRecalculation;
import com.utn.socialnotifications.bienestar.model.WellbeingRecalculationId;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

/**
 * Repository for the deferred recalculations.
 */
@SuppressWarnings("PMD.CommentSize")
public interface WellbeingRecalculationRepository
        extends JpaRepository<WellbeingRecalculation, WellbeingRecalculationId> {

    /**
     * Finds the pending recalculation of one pair.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @return the pending row when it exists.
     */
    Optional<WellbeingRecalculation> findByStudentIdAndCourseId(UUID studentId, UUID courseId);

    /**
     * Finds the due recalibrations, oldest first. Locks the rows so two replicas never claim the
     * same pair; the caller must run inside a transaction and delete what it claims.
     *
     * @param now current moment.
     * @param pageable batch size.
     * @return due rows.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<WellbeingRecalculation> findByDueAtLessThanEqualOrderByDueAtAsc(Instant now, Pageable pageable);
}
