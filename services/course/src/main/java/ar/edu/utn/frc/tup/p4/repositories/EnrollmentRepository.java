package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data repository for Enrollment entities.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface EnrollmentRepository extends JpaRepository<Enrollment, UUID> {

    /** Query parameter name used by organization-scoped queries. */
    String ORGANIZATION_ID_PARAMETER = "organizationId";

    /** Name of the query parameter that carries the Course Cohort identifier. */
    String COHORT_PARAM = "courseCohortId";

    /** Projection for grouped final academic status counts. */
    interface AcademicStatusCount {
        /**
         * Returns the final academic status code.
         *
         * @return final academic status code
         */
        String getFinalAcademicStatus();

        /**
         * Returns the count of enrollments with this status.
         *
         * @return number of enrollments
         */
        Long getCount();
    }

    /**
     * Checks whether a student already holds an active enrollment in a cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @param studentId external student identifier
     * @return true when an active enrollment already exists
     */
    boolean existsByCourseCohortIdAndStudentIdAndActiveTrue(UUID courseCohortId, UUID studentId);

    /**
     * Checks for an active enrollment in a given status (gates content access).
     * @param courseCohortId Course Cohort identifier
     * @param studentId external student identifier
     * @param status enrollment status that must match
     * @return true when a matching active enrollment exists
     */
    boolean existsByCourseCohortIdAndStudentIdAndStatusAndActiveTrue(
            UUID courseCohortId, UUID studentId, EnrollmentStatus status);

    /**
     * Finds an active Enrollment by its identifier.
     *
     * @param id Enrollment identifier
     * @return active Enrollment if present
     */
    Optional<Enrollment> findByIdAndActiveTrue(UUID id);

    /**
     * Finds a student's active Enrollment in a Course Cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @param studentId external student identifier
     * @return active Enrollment if present
     */
    Optional<Enrollment> findByCourseCohortIdAndStudentIdAndActiveTrue(UUID courseCohortId, UUID studentId);

    /**
     * Lists current validated enrollments for a membership projection replay.
     * @param courseCohortId identifier of the course cohort
     * @param status status of the enrollment
     * @return active enrollments matching the criteria
     */
    List<Enrollment> findByCourseCohortIdAndStatusAndActiveTrue(
            UUID courseCohortId, EnrollmentStatus status);

    /**
     * Finds any existing Enrollment for a student in a Course Cohort,
     * regardless of active status.
     *
     * @param courseCohortId Course Cohort identifier
     * @param studentId external student identifier
     * @return existing Enrollment if present
     */
    Optional<Enrollment> findFirstByCourseCohortIdAndStudentId(UUID courseCohortId, UUID studentId);

    /**
     * Lists the active enrollments of a Course Cohort with a student number.
     *
     * @param courseCohortId Course Cohort identifier
     * @return the active enrollments with a student number
     */
    @Query("""
        SELECT e FROM Enrollment e
        WHERE e.courseCohort.id = :courseCohortId
          AND e.active = true
          AND e.studentNumber IS NOT NULL
        """)
    List<Enrollment> findActiveWithStudentNumber(@Param(COHORT_PARAM) UUID courseCohortId);

    /**
     * Lists the active enrollments of a Course Cohort, optionally filtered by status.
     *
     * @param courseCohortId Course Cohort identifier
     * @param status optional enrollment status filter
     * @param pageable pagination parameters
     * @return paginated active enrollments of the Course Cohort
     */
    @Query(value = """
        SELECT e FROM Enrollment e
        WHERE e.courseCohort.id = :courseCohortId
          AND e.active = true
          AND (:status IS NULL OR e.status = :status)
        ORDER BY e.enrolledDatetime DESC
        """,
        countQuery = """
        SELECT count(e) FROM Enrollment e
        WHERE e.courseCohort.id = :courseCohortId
          AND e.active = true
          AND (:status IS NULL OR e.status = :status)
        """)
    Page<Enrollment> findByCourseCohortIdAndStatus(
            @Param(COHORT_PARAM) UUID courseCohortId,
            @Param("status") EnrollmentStatus status,
            Pageable pageable);

    /**
     * Finds all active Enrollments for a student,
     * eagerly fetching cohort, course base and professors.
     *
     * @param studentId external student identifier
     * @return list of active enrollments for the student
     */
    default List<Enrollment> findAllByStudentIdAndActiveTrue(UUID studentId) {
        return findAllByStudentIdAndActiveTrueScoped(studentId, OrganizationScope.current());
    }

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param studentId query argument
     * @param organizationId query argument
     * @return matching rows
     */
    @Query("SELECT DISTINCT e FROM Enrollment e "
            + "JOIN FETCH e.courseCohort cc "
            + "JOIN FETCH cc.courseBase cb "
            + "LEFT JOIN FETCH cc.professors "
            + "WHERE e.studentId = :studentId AND e.active = true "
            + "AND (:organizationId IS NULL OR cb.organizationId = :organizationId) "
            + "ORDER BY e.enrolledDatetime DESC, e.id ASC")
    List<Enrollment> findAllByStudentIdAndActiveTrueScoped(
            @Param("studentId") UUID studentId, @Param(ORGANIZATION_ID_PARAMETER) UUID organizationId);

    /**
     * Finds a page of the active Enrollments of a student, newest cohort first.
     * @param studentId external student identifier
     * @param statuses enrollment statuses that count as the student's courses
     * @param cohortStatus optional cohort lifecycle status filter
     * @param pageable pagination parameters
     * @return paginated active enrollments of the student
     */
    default Page<Enrollment> findPageByStudent(UUID studentId,
                                               Collection<EnrollmentStatus> statuses,
                                               CohortStatus cohortStatus, Pageable pageable) {
        return findPageByStudent(studentId, statuses, cohortStatus, null, pageable);
    }

    /**
     * Finds a page of active Enrollments of a student matching a search pattern.
     * @param studentId external student identifier
     * @param statuses enrollment statuses that count as the student's courses
     * @param cohortStatus optional cohort lifecycle status filter
     * @param searchPattern optional search pattern
     * @param pageable pagination parameters
     * @return paginated active enrollments of the student
     */
    default Page<Enrollment> findPageByStudent(UUID studentId,
                                               Collection<EnrollmentStatus> statuses,
                                               CohortStatus cohortStatus,
                                               String searchPattern, Pageable pageable) {
        return findPageByStudentScoped(studentId, statuses, cohortStatus, searchPattern,
                OrganizationScope.current(), pageable);
    }

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param studentId query argument
     * @param statuses query argument
     * @param cohortStatus query argument
     * @param searchPattern query argument
     * @param organizationId query argument
     * @param pageable query argument
     * @return matching rows
     */
    @Query(value = """
        SELECT e FROM Enrollment e
        JOIN FETCH e.courseCohort cc
        JOIN FETCH cc.courseBase cb
        WHERE e.studentId = :studentId
          AND e.active = true
          AND cc.active = true
          AND cb.active = true
          AND (cast(:organizationId as java.util.UUID) IS NULL OR cb.organizationId = :organizationId)
          AND e.status IN :statuses
          AND (:cohortStatus IS NULL OR cc.status = :cohortStatus)
          AND (:searchPattern IS NULL
               OR lower(cb.name) LIKE :searchPattern
               OR lower(coalesce(cb.shortName, '')) LIKE :searchPattern
               OR lower(coalesce(cb.shortDescription, '')) LIKE :searchPattern
               OR lower(coalesce(cc.invitationCode, '')) LIKE :searchPattern)
        ORDER BY cc.startDate DESC, cc.createdDatetime DESC
        """,
        countQuery = """
        SELECT count(e) FROM Enrollment e
        JOIN e.courseCohort cc
        JOIN cc.courseBase cb
        WHERE e.studentId = :studentId
          AND e.active = true
          AND cc.active = true
          AND cb.active = true
          AND (cast(:organizationId as java.util.UUID) IS NULL OR cb.organizationId = :organizationId)
          AND e.status IN :statuses
          AND (:cohortStatus IS NULL OR cc.status = :cohortStatus)
          AND (:searchPattern IS NULL
               OR lower(cb.name) LIKE :searchPattern
               OR lower(coalesce(cb.shortName, '')) LIKE :searchPattern
               OR lower(coalesce(cb.shortDescription, '')) LIKE :searchPattern
               OR lower(coalesce(cc.invitationCode, '')) LIKE :searchPattern)
        """)
    Page<Enrollment> findPageByStudentScoped(
            @Param("studentId") UUID studentId,
            @Param("statuses") Collection<EnrollmentStatus> statuses,
            @Param("cohortStatus") CohortStatus cohortStatus,
            @Param("searchPattern") String searchPattern,
            @Param(ORGANIZATION_ID_PARAMETER) UUID organizationId,
            Pageable pageable);

    /**
     * Counts the active Enrollments of a Course Cohort in any of the given statuses.
     *
     * @param courseCohortId Course Cohort identifier
     * @param statuses enrollment statuses to count
     * @return number of matching active Enrollments
     */
    long countByCourseCohortIdAndStatusInAndActiveTrue(
            UUID courseCohortId, Collection<EnrollmentStatus> statuses);

    /**
     * Counts the active Enrollments of a cohort in a status that still have
     * no final academic status.
     *
     * @param courseCohortId Course Cohort identifier
     * @param status enrollment status to count
     * @return number of matching Enrollments without final academic status
     */
    long countByCourseCohortIdAndStatusAndActiveTrueAndFinalAcademicStatusIsNull(
            UUID courseCohortId, EnrollmentStatus status);

    /**
     * Counts active validated enrollments independently from their final status.
     *
     * @param courseCohortId Course Cohort identifier
     * @param status enrollment status to count
     * @return count of matching active enrollments
     */
    long countByCourseCohortIdAndStatusAndActiveTrue(UUID courseCohortId, EnrollmentStatus status);

    /**
     * Counts final academic statuses for active validated enrollments in a cohort.
     * @param courseCohortId cohort identifier
     * @param status enrollment status to aggregate
     * @return grouped status counts
     */
    @Query("""
        SELECT e.finalAcademicStatus AS finalAcademicStatus, count(e) AS count
        FROM Enrollment e
        WHERE e.courseCohort.id = :courseCohortId
          AND e.active = true
          AND e.status = :status
          AND e.finalAcademicStatus IS NOT NULL
        GROUP BY e.finalAcademicStatus
        ORDER BY e.finalAcademicStatus ASC
        """)
    List<AcademicStatusCount> countFinalAcademicStatusByCohort(
            @Param("courseCohortId") UUID courseCohortId, @Param("status") EnrollmentStatus status);

    /**
     * Lists the students with an active VALIDATED enrollment in a cohort, the
     * ones a cohort-wide notice is addressed to.
     *
     * @param courseCohortId Course Cohort identifier
     * @return distinct student identifiers
     */
    @Query("""
        SELECT DISTINCT e.studentId FROM Enrollment e
        WHERE e.courseCohort.id = :courseCohortId
          AND e.active = true
          AND e.status = ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus.VALIDATED
        """)
    List<UUID> findValidatedStudentIds(@Param(COHORT_PARAM) UUID courseCohortId);

    /**
     * Counts the active enrollments of a cohort per status, the same rows the
     * enrollments listing returns for each status filter.
     *
     * @param courseCohortId Course Cohort identifier
     * @return rows of status and count, only for the statuses that have enrollments
     */
    @Query("""
        SELECT e.status, count(e) FROM Enrollment e
        WHERE e.courseCohort.id = :courseCohortId
          AND e.active = true
        GROUP BY e.status
        """)
    List<Object[]> countActiveByStatus(@Param(COHORT_PARAM) UUID courseCohortId);

    /**
     * Counts the enrollments of a cohort that ended in a withdrawal.
     *
     * @param courseCohortId Course Cohort identifier
     * @return number of withdrawn enrollments
     */
    @Query("""
        SELECT count(e) FROM Enrollment e
        WHERE e.courseCohort.id = :courseCohortId
          AND e.active = false
          AND EXISTS (SELECT w.id FROM EnrollmentWithdrawal w WHERE w.enrollment = e)
        """)
    long countWithdrawn(@Param(COHORT_PARAM) UUID courseCohortId);

    /**
     * Counts the active enrollments of every non-deleted cohort per status,
     * only those of the gateway organization when one is in scope.
     *
     * @return rows of status and count, only for the statuses that have enrollments
     */
    default List<Object[]> countAllActiveByStatus() {
        return countAllActiveByStatusScoped(OrganizationScope.current());
    }

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param organizationId query argument
     * @return rows of status and count
     */
    @Query("""
        SELECT e.status, count(e) FROM Enrollment e
        WHERE e.courseCohort.active = true
          AND e.active = true
          AND (cast(:organizationId as java.util.UUID) IS NULL
               OR e.courseCohort.courseBase.organizationId = :organizationId)
        GROUP BY e.status
        """)
    List<Object[]> countAllActiveByStatusScoped(@Param(ORGANIZATION_ID_PARAMETER) UUID organizationId);

    /**
     * Counts the withdrawn enrollments of every non-deleted cohort, only those
     * of the gateway organization when one is in scope.
     *
     * @return number of withdrawn enrollments
     */
    default long countAllWithdrawn() {
        return countAllWithdrawnScoped(OrganizationScope.current());
    }

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param organizationId query argument
     * @return number of withdrawn enrollments
     */
    @Query("""
        SELECT count(e) FROM Enrollment e
        WHERE e.courseCohort.active = true
          AND e.active = false
          AND EXISTS (SELECT w.id FROM EnrollmentWithdrawal w WHERE w.enrollment = e)
          AND (cast(:organizationId as java.util.UUID) IS NULL
               OR e.courseCohort.courseBase.organizationId = :organizationId)
        """)
    long countAllWithdrawnScoped(@Param(ORGANIZATION_ID_PARAMETER) UUID organizationId);

    /** An active Enrollment without legajo, with the organization its student belongs to. */
    interface MissingStudentNumber {
        /**
         * Returns the Enrollment identifier.
         * @return Enrollment identifier
         */
        UUID getId();

        /**
         * Returns the student of the Enrollment.
         * @return external student identifier
         */
        UUID getStudentId();

        /**
         * Returns the organization that owns the cohort.
         * @return organization identifier
         */
        UUID getOrganizationId();
    }

    /**
     * Lists, by id, the active Enrollments that have no legajo yet, starting after a given one.
     * @param afterId last Enrollment identifier of the previous page
     * @param pageable page size; the page number is always 0
     * @return the next active Enrollments without legajo, by id
     */
    @Query("""
        SELECT e.id AS id, e.studentId AS studentId, b.organizationId AS organizationId
        FROM Enrollment e JOIN e.courseCohort c JOIN c.courseBase b
        WHERE e.active = true
          AND (e.studentNumber IS NULL OR TRIM(e.studentNumber) = '')
          AND e.id > :afterId
        ORDER BY e.id
        """)
    List<MissingStudentNumber> findMissingStudentNumber(@Param("afterId") UUID afterId, Pageable pageable);

    /**
     * Stores the legajo of an Enrollment that still has none; one that got it meanwhile is kept.
     * @param id Enrollment identifier
     * @param studentNumber legajo to store
     * @return 1 when it was stored, 0 when the Enrollment already had one
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
        UPDATE Enrollment e SET e.studentNumber = :studentNumber
        WHERE e.id = :id AND (e.studentNumber IS NULL OR TRIM(e.studentNumber) = '')
        """)
    int fillMissingStudentNumber(@Param("id") UUID id, @Param("studentNumber") String studentNumber);
}
