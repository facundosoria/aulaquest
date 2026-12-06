package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.entities.CohortStudentId;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentActivitySummary;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data JPA repository for managing {@link StudentActivitySummary} entities.
 */
@Repository
public interface StudentActivitySummaryRepository extends JpaRepository<StudentActivitySummary, CohortStudentId> {

    /**
     * Finds all student activity summaries for a given course/cohort.
     *
     * @param courseId course identifier
     * @return list of activity summaries
     */
    List<StudentActivitySummary> findByCourseId(String courseId);

    /**
     * Summaries of every course of one organization, by course then student,
     * so the panel never reorders itself. RLS still applies.
     *
     * @param organizationId organization whose courses are read
     * @return list of activity summaries, one per enrollment
     */
    List<StudentActivitySummary> findByOrganizationIdOrderByCourseIdAscStudentIdAsc(UUID organizationId);

    /**
     * Finds a student's activity summary in a specific course/cohort.
     *
     * @param courseId course identifier
     * @param studentId student identifier
     * @return optional containing the activity summary if found
     */
    Optional<StudentActivitySummary> findByCourseIdAndStudentId(String courseId, String studentId);

    /**
     * Finds student activity summaries for a given course filtered by risk level.
     *
     * @param courseId course identifier
     * @param riskLevel academic risk level
     * @return list of activity summaries matching the risk level
     */
    List<StudentActivitySummary> findByCourseIdAndRiskLevel(String courseId, RiskLevel riskLevel);

    /**
     * Whether a course has at least one activity summary: one row is read,
     * not the whole cohort.
     *
     * @param courseId course identifier
     * @return true when the course has a summary
     */
    boolean existsByCourseId(String courseId);

    /**
     * Whether a course has at least one summary with one of the risk levels.
     *
     * @param courseId course identifier
     * @param riskLevels risk levels that count
     * @return true when some student of the course has one of them
     */
    boolean existsByCourseIdAndRiskLevelIn(String courseId, Collection<RiskLevel> riskLevels);

    /**
     * Counts total student summaries recorded in a given course/cohort.
     *
     * @param courseId course identifier
     * @return total count of summaries
     */
    long countByCourseId(String courseId);

    /**
     * Courses with at least one activity summary.
     *
     * @return the distinct course identifiers
     */
    @Query("select distinct e.courseId from StudentActivitySummary e")
    List<String> findDistinctCourseIds();

    /**
     * Finds organizations represented by summaries for one course.
     *
     * @param courseId course identifier
     * @return the distinct organization identifiers
     */
    @Query("select distinct e.organizationId from StudentActivitySummary e where e.courseId = :courseId")
    List<UUID> findDistinctOrganizationIdsByCourseId(String courseId);

    // The four aggregates below feed the platform overview (B3): they read
    // only the rows the RLS scope of the transaction lets through.
    /**
     * Enrollments per risk level.
     *
     * @return one row per level with enrollments, empty when none
     */
    @Query("""
            select e.riskLevel as riskLevel, count(e) as enrollments
            from StudentActivitySummary e
            group by e.riskLevel
            """)
    List<RiskLevelCount> countEnrollmentsByRiskLevel();

    /**
     * Distinct students with at least one enrollment.
     *
     * @return the number of students
     */
    @Query("select count(distinct e.studentId) from StudentActivitySummary e")
    long countDistinctStudents();

    /**
     * Distinct students whose last activity is at or after an instant.
     *
     * @param since start of the window, inclusive
     * @return the number of students active in the window
     */
    @Query("""
            select count(distinct e.studentId)
            from StudentActivitySummary e
            where e.lastActivityAt >= :since
            """)
    long countDistinctStudentsActiveSince(@Param("since") OffsetDateTime since);

    /**
     * Challenges passed and failed over every enrollment.
     *
     * @return the totals, null inside when there are no enrollments
     */
    @Query("""
            select sum(e.challengesPassed) as passed, sum(e.challengesFailed) as failed
            from StudentActivitySummary e
            """)
    ChallengeOutcomeTotals sumChallengeOutcomes();
}
