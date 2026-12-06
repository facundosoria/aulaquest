package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AttendanceClassStatus;
import ar.edu.utn.frc.tup.p4.entities.AttendanceMethod;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** Persistence of the classes of a Course Cohort. */
@Repository
public interface ClassSessionRepository extends JpaRepository<ClassSession, UUID> {

    /**
     * Lists the classes of a cohort from the oldest to the newest.
     *
     * @param courseCohortId Course Cohort identifier
     * @return the classes of the cohort
     */
    List<ClassSession> findByCourseCohortIdOrderByClassDateAscCreatedDatetimeAsc(UUID courseCohortId);

    /**
     * Lists the classes of a cohort from the oldest to the newest with pagination.
     *
     * @param courseCohortId Course Cohort identifier
     * @param pageable pagination parameters
     * @return page of classes of the cohort
     */
    Page<ClassSession> findByCourseCohortIdOrderByClassDateAscCreatedDatetimeAsc(UUID courseCohortId, Pageable pageable);

    /**
     * Lists the classes a cohort has on a given day.
     *
     * @param courseCohortId Course Cohort identifier
     * @param classDate day of the classes
     * @return the classes of that day
     */
    List<ClassSession> findByCourseCohortIdAndClassDateOrderByCreatedDatetimeAsc(
            UUID courseCohortId, LocalDate classDate);

    /**
     * Tells whether a cohort already has a class on a given day.
     *
     * @param courseCohortId Course Cohort identifier
     * @param classDate day of the class
     * @return true when attendance was started that day
     */
    boolean existsByCourseCohortIdAndClassDate(UUID courseCohortId, LocalDate classDate);

    /**
     * Lists the classes a cohort has on a given day with pagination.
     *
     * @param courseCohortId Course Cohort identifier
     * @param classDate day of the classes
     * @param pageable pagination parameters
     * @return page of classes of that day
     */
    Page<ClassSession> findByCourseCohortIdAndClassDateOrderByCreatedDatetimeAsc(
            UUID courseCohortId, LocalDate classDate, Pageable pageable);

    /**
     * Lists the classes of a cohort between two days, both included.
     *
     * @param courseCohortId Course Cohort identifier
     * @param from first day of the range
     * @param to last day of the range
     * @return the classes of the range
     */
    List<ClassSession> findByCourseCohortIdAndClassDateBetween(UUID courseCohortId, LocalDate from, LocalDate to);

    /**
     * Lists the classes of a method and status that nobody has touched since a moment.
     *
     * @param method how the class takes attendance
     * @param status whether the class is open or closed
     * @param lastUpdatedBefore only the classes last changed before this moment
     * @return the classes that match
     */
    List<ClassSession> findByMethodAndStatusAndLastUpdatedDatetimeBefore(
            AttendanceMethod method, AttendanceClassStatus status, LocalDateTime lastUpdatedBefore);
}
