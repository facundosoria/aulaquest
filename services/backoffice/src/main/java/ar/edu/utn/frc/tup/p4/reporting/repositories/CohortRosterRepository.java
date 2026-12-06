package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.entities.CohortRoster;
import ar.edu.utn.frc.tup.p4.reporting.entities.CohortStudentId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data JPA repository for managing {@link CohortRoster} entities.
 */
@Repository
public interface CohortRosterRepository extends JpaRepository<CohortRoster, CohortStudentId> {

    /**
     * Finds all enrolled students in a given course/cohort.
     *
     * @param courseId course identifier
     * @return list of student roster records
     */
    List<CohortRoster> findByCourseId(String courseId);

    /**
     * Finds a specific enrollment record by course and student identifiers.
     *
     * @param courseId course identifier
     * @param studentId student identifier
     * @return optional containing the roster record if found
     */
    Optional<CohortRoster> findByCourseIdAndStudentId(String courseId, String studentId);

    /**
     * Checks if a student is enrolled in a specific course/cohort.
     *
     * @param courseId course identifier
     * @param studentId student identifier
     * @return true if enrolled, false otherwise
     */
    boolean existsByCourseIdAndStudentId(String courseId, String studentId);

    /**
     * Counts total enrolled students in a given course/cohort.
     *
     * @param courseId course identifier
     * @return total count of enrolled students
     */
    long countByCourseId(String courseId);

    /**
     * Courses with at least one enrolled student.
     *
     * @return the distinct course identifiers
     */
    @Query("select distinct e.courseId from CohortRoster e")
    List<String> findDistinctCourseIds();

    /**
     * Organizations with enrolled students in one course.
     *
     * @param courseId course identifier
     * @return distinct organization identifiers with roster rows
     */
    @Query("select distinct e.organizationId from CohortRoster e where e.courseId = :courseId")
    List<UUID> findDistinctOrganizationIdsByCourseId(@Param("courseId") String courseId);

    /**
     * Counts distinct enrolled students per course for an organization.
     *
     * @param organizationId organization owning the rosters
     * @param courseIds      target course identifiers
     * @return pairs of {@code [courseId, count]}
     */
    @Query("select r.courseId, count(distinct r.studentId) from CohortRoster r "
            + "where r.organizationId = :organizationId and r.courseId in :courseIds "
            + "group by r.courseId")
    List<Object[]> countStudentsByOrganizationAndCourseIds(
            @Param("organizationId") UUID organizationId,
            @Param("courseIds") Collection<String> courseIds);
}
