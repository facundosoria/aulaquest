package com.utn.socialnotifications.bienestar.repository;

import com.utn.socialnotifications.bienestar.model.WellbeingCurrent;
import com.utn.socialnotifications.bienestar.model.WellbeingCurrentId;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for the running wellbeing result, per student and course.
 */
public interface WellbeingCurrentRepository extends JpaRepository<WellbeingCurrent, WellbeingCurrentId> {

    /**
     * Finds the running result of one student in one course.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @return the row when a calculation already ran.
     */
    Optional<WellbeingCurrent> findByStudentIdAndCourseId(UUID studentId, UUID courseId);
}
