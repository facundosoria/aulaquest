package com.utn.socialnotifications.bienestar.repository;

import com.utn.socialnotifications.bienestar.model.WellbeingStateChange;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for the state transition history.
 */
public interface WellbeingStateChangeRepository extends JpaRepository<WellbeingStateChange, Long> {

    /**
     * Finds the latest transition of one student in one course.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @return the newest transition when one exists.
     */
    Optional<WellbeingStateChange> findTopByStudentIdAndCourseIdOrderByOccurredAtDescIdDesc(
            UUID studentId, UUID courseId);

    /**
     * Counts the transitions already announced since a moment; used by the weekly cap.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @param from first moment included.
     * @return announced transitions after the moment.
     */
    long countByStudentIdAndCourseIdAndNotifiedTrueAndOccurredAtAfter(UUID studentId, UUID courseId,
                                                                      Instant from);
}
