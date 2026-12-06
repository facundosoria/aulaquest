package com.utn.socialnotifications.bienestar.repository;

import com.utn.socialnotifications.bienestar.model.WellbeingSignals;
import com.utn.socialnotifications.bienestar.model.WellbeingSignalsId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/**
 * Repository for the latest known value of every external signal, per student and course.
 */
@SuppressWarnings("PMD.CommentSize")
public interface WellbeingSignalsRepository extends JpaRepository<WellbeingSignals, WellbeingSignalsId> {

    /**
     * Finds the signals of one enrolled student in one course.
     *
     * @param studentId student identifier.
     * @param courseId course identifier.
     * @return the row when it exists.
     */
    Optional<WellbeingSignals> findByStudentIdAndCourseId(UUID studentId, UUID courseId);

    /**
     * Finds every active student of a course; used by the daily recalculation.
     *
     * @param courseId course identifier.
     * @return active rows of the course.
     */
    List<WellbeingSignals> findByCourseIdAndActiveTrue(UUID courseId);

    /**
     * Finds every active pair of the platform; used by the daily recalculation.
     *
     * @return active rows.
     */
    List<WellbeingSignals> findByActiveTrue();

    /**
     * Finds a page of active pairs; used by the bulk recalculation job to avoid loading
     * the full table into memory.
     *
     * @param pageable paging and sorting parameters.
     * @return one page of active rows.
     */
    Page<WellbeingSignals> findByActiveTrue(Pageable pageable);

    /**
     * Finds every distinct active course identifier without loading entities into memory.
     *
     * @return distinct active course identifiers.
     */
    @Query("SELECT DISTINCT s.courseId FROM WellbeingSignals s WHERE s.active = true")
    List<UUID> findDistinctActiveCourseIds();
}
