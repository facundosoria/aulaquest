package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Service for calculating and updating student academic risk levels.
 */
public interface StudentRiskRecomputationService {

    /**
     * Recomputes the academic risk level for a single student in a course.
     *
     * @param courseId course identifier
     * @param studentId student identifier
     * @param now reference evaluation instant (null defaults to UTC now)
     * @return updated student activity summary DTO
     */
    StudentActivitySummaryDto recomputeStudentRisk(String courseId, String studentId, OffsetDateTime now);

    /**
     * Same as above; firstEvaluation marks a summary the caller just created.
     * @param courseId course identifier
     * @param studentId student identifier
     * @param now reference evaluation instant (null defaults to UTC now)
     * @param firstEvaluation true if never evaluated (no transition emitted)
     * @return updated student activity summary DTO
     */
    StudentActivitySummaryDto recomputeStudentRisk(String courseId, String studentId, OffsetDateTime now,
            boolean firstEvaluation);

    /**
     * Recomputes academic risk levels for all students in a given course/cohort.
     *
     * @param courseId course identifier
     * @param now reference evaluation instant (null defaults to UTC now)
     * @return list of updated student activity summary DTOs
     */
    List<StudentActivitySummaryDto> recomputeCourseRisk(String courseId, OffsetDateTime now);
}
