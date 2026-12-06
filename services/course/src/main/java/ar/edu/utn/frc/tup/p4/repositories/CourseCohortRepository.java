package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CalibrationStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data repository for Course Cohort entities.
 */
@Repository
@SuppressWarnings({"PMD.AvoidDuplicateLiterals", "PMD.CommentSize"})
public interface CourseCohortRepository extends JpaRepository<CourseCohort, UUID> {

    /** Applies the gateway organization to every identifier lookup. */
    @Override
    default Optional<CourseCohort> findById(UUID id) {
        UUID organizationId = OrganizationScope.current();
        return organizationId == null ? findUnscopedById(id)
                : findByIdAndCourseBaseOrganizationId(id, organizationId);
    }

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param id query argument
     * @return matching rows
     */
    @Query("SELECT cohort FROM CourseCohort cohort WHERE cohort.id = :id")
    Optional<CourseCohort> findUnscopedById(@Param("id") UUID id);

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param id query argument
     * @param organizationId query argument
     * @return matching rows
     */
    Optional<CourseCohort> findByIdAndCourseBaseOrganizationId(UUID id, UUID organizationId);

    /**
     * Reads the organization that owns a Course Cohort without loading the cohort.
     *
     * @param id Course Cohort identifier
     * @return the owning organization, empty when the cohort does not exist
     */
    @Query("SELECT cohort.courseBase.organizationId FROM CourseCohort cohort WHERE cohort.id = :id")
    Optional<UUID> findOrganizationIdById(@Param("id") UUID id);

    /**
     * Checks if an active Course Cohort exists by its identifier.
     * @param id Course Cohort identifier
     * @return true if an active Course Cohort exists, false otherwise
     */
    default boolean existsByIdAndActiveTrue(UUID id) {
        UUID organizationId = OrganizationScope.current();
        return organizationId == null ? existsUnscopedByIdAndActiveTrue(id)
                : existsByIdAndActiveTrueAndCourseBaseOrganizationId(id, organizationId);
    }

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param id query argument
     * @return matching rows
     */
    boolean existsUnscopedByIdAndActiveTrue(UUID id);

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param id query argument
     * @param organizationId query argument
     * @return matching rows
     */
    boolean existsByIdAndActiveTrueAndCourseBaseOrganizationId(UUID id, UUID organizationId);

    /**
     * Finds an active Course Cohort by its identifier.
     * @param id Course Cohort identifier
     * @return active Course Cohort if present
     */
    default Optional<CourseCohort> findByIdAndActiveTrue(UUID id) {
        UUID organizationId = OrganizationScope.current();
        return organizationId == null ? findUnscopedByIdAndActiveTrue(id)
                : findByIdAndActiveTrueAndCourseBaseOrganizationId(id, organizationId);
    }

    /** Internal repository query used by the tenant-aware facade. Loads the Course Base
     * so callers outside a transaction can read the cohort organization.
     *
     * @param id query argument
     * @return matching rows
     */
    @EntityGraph(attributePaths = "courseBase")
    Optional<CourseCohort> findUnscopedByIdAndActiveTrue(UUID id);

    /** Internal repository query used by the tenant-aware facade. Loads the Course Base
     * so callers outside a transaction can read the cohort organization.
     *
     * @param id query argument
     * @param organizationId query argument
     * @return matching rows
     */
    @EntityGraph(attributePaths = "courseBase")
    Optional<CourseCohort> findByIdAndActiveTrueAndCourseBaseOrganizationId(UUID id, UUID organizationId);

    /**
     * Reads a cohort's persisted owner for callbacks without a request organization.
     *
     * @param id course cohort identifier
     * @return organization identifier when the active cohort exists
     */
    @Query("SELECT cohort.courseBase.organizationId FROM CourseCohort cohort "
            + "WHERE cohort.id = :id AND cohort.active = TRUE")
    Optional<UUID> findUnscopedOrganizationIdByIdAndActiveTrue(@Param("id") UUID id);

    /**
     * Finds and locks a cohort while changing its parameter configuration.
     * @param id course cohort identifier
     * @return locked active course cohort if present
     */
    default Optional<CourseCohort> findByIdAndActiveTrueForParameterUpdate(UUID id) {
        UUID organizationId = OrganizationScope.current();
        return organizationId == null ? findUnscopedByIdAndActiveTrueForParameterUpdate(id)
                : findScopedByIdAndActiveTrueForParameterUpdate(id, organizationId);
    }

    /** Internal lock query without HTTP organization, for background work.
     * @param id course cohort identifier
     * @return locked active cohort
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT cohort FROM CourseCohort cohort "
            + "WHERE cohort.id = :id AND cohort.active = true")
    Optional<CourseCohort> findUnscopedByIdAndActiveTrueForParameterUpdate(@Param("id") UUID id);

    /** Internal lock query scoped to the active organization.
     * @param id course cohort identifier
     * @param organizationId active organization
     * @return locked active cohort
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT cohort FROM CourseCohort cohort WHERE cohort.id = :id "
            + "AND cohort.active = true AND cohort.courseBase.organizationId = :organizationId")
    Optional<CourseCohort> findScopedByIdAndActiveTrueForParameterUpdate(
            @Param("id") UUID id, @Param("organizationId") UUID organizationId);

    /**
     * Finds and locks an active Course Cohort for a state transition.
     *
     * @param id Course Cohort identifier
     * @return locked active Course Cohort if present
     */
    default Optional<CourseCohort> findByIdAndActiveTrueForUpdate(UUID id) {
        UUID organizationId = OrganizationScope.current();
        return organizationId == null ? findUnscopedByIdAndActiveTrueForUpdate(id)
                : findScopedByIdAndActiveTrueForUpdate(id, organizationId);
    }

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param id query argument
     * @return matching rows
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT cohort FROM CourseCohort cohort "
            + "WHERE cohort.id = :id AND cohort.active = true")
    Optional<CourseCohort> findUnscopedByIdAndActiveTrueForUpdate(@Param("id") UUID id);

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param id query argument
     * @param organizationId query argument
     * @return matching rows
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT cohort FROM CourseCohort cohort WHERE cohort.id = :id "
            + "AND cohort.active = true AND cohort.courseBase.organizationId = :organizationId")
    Optional<CourseCohort> findScopedByIdAndActiveTrueForUpdate(
            @Param("id") UUID id, @Param("organizationId") UUID organizationId);

    /**
     * Finds active AI cohorts by status and start dates, minus a calibration status.
     * @param status cohort lifecycle status
     * @param calibrationStatus calibration status to leave out
     * @param from first start date included
     * @param to last start date included
     * @return matching cohorts
     */
    @Query("SELECT cohort FROM CourseCohort cohort "
            + "WHERE cohort.active = true AND cohort.status = :status "
            + "AND (cohort.aiEnabled = true OR cohort.aiRequestedAt IS NOT NULL) "
            + "AND cohort.calibrationStatus <> :calibrationStatus "
            + "AND cohort.startDate BETWEEN :from AND :to")
    List<CourseCohort> findUsingAiWithoutCalibrationStartingBetween(
            @Param("status") CohortStatus status,
            @Param("calibrationStatus") CalibrationStatus calibrationStatus,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    /**
     * Reads a batch of cohorts with pending calibration to reconcile.
     * Filters cohorts with pending calibration that have requested calibration
     * (aiRequestedAt != null) or that currently have AI enabled (aiEnabled = true,
     * which serves as an intentional safety net for suspended cohorts whose calibration
     * status reverted to PENDING). Loads the Course Base because the job runs
     * outside a transaction and reads the cohort organization.
     *
     * @param archived status to leave out
     * @param pending pending calibration status
     * @param checkedBefore last checked cutoff instant
     * @param afterId last processed id, null for first batch
     * @param pageable batch size
     * @return cohorts waiting for calibration reconciliation
     */
    @EntityGraph(attributePaths = "courseBase")
    @Query("SELECT cohort FROM CourseCohort cohort "
            + "WHERE cohort.active = true "
            + "AND cohort.status <> :archived "
            + "AND cohort.calibrationStatus = :pending "
            + "AND (cohort.aiRequestedAt IS NOT NULL OR cohort.aiEnabled = true) "
            + "AND (cast(:checkedBefore as java.time.Instant) IS NULL OR cohort.calibrationCheckedAt IS NULL "
            + "     OR cohort.calibrationCheckedAt <= :checkedBefore) "
            + "AND (cast(:afterId as java.util.UUID) IS NULL OR cohort.id > :afterId) "
            + "ORDER BY cohort.id")
    List<CourseCohort> findForCalibrationReconcileAfter(
            @Param("archived") CohortStatus archived,
            @Param("pending") CalibrationStatus pending,
            @Param("checkedBefore") Instant checkedBefore,
            @Param("afterId") UUID afterId,
            Pageable pageable);

    /**
     * Finds active Course Cohorts by Course Base identifier.
     * @param courseBaseId Course Base identifier
     * @return active Course Cohorts
     */
    default List<CourseCohort> findAllByCourseBaseIdAndActiveTrue(UUID courseBaseId) {
        UUID organizationId = OrganizationScope.current();
        return organizationId == null ? findAllUnscopedByCourseBaseIdAndActiveTrue(courseBaseId)
                : findAllByCourseBaseIdAndActiveTrueAndCourseBaseOrganizationId(courseBaseId, organizationId);
    }

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param courseBaseId query argument
     * @return matching rows
     */
    List<CourseCohort> findAllUnscopedByCourseBaseIdAndActiveTrue(UUID courseBaseId);

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param courseBaseId query argument
     * @param organizationId query argument
     * @return matching rows
     */
    List<CourseCohort> findAllByCourseBaseIdAndActiveTrueAndCourseBaseOrganizationId(
            UUID courseBaseId, UUID organizationId);

    /**
     * Checks whether a Course Base has any associated active Course Cohort.
     * @param courseBaseId Course Base identifier
     * @return true when at least one active cohort exists
     */
    default boolean existsByCourseBaseIdAndActiveTrue(UUID courseBaseId) {
        UUID organizationId = OrganizationScope.current();
        return organizationId == null ? existsUnscopedByCourseBaseIdAndActiveTrue(courseBaseId)
                : existsByCourseBaseIdAndActiveTrueAndCourseBaseOrganizationId(courseBaseId, organizationId);
    }

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param courseBaseId query argument
     * @return matching rows
     */
    boolean existsUnscopedByCourseBaseIdAndActiveTrue(UUID courseBaseId);

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param courseBaseId query argument
     * @param organizationId query argument
     * @return matching rows
     */
    boolean existsByCourseBaseIdAndActiveTrueAndCourseBaseOrganizationId(
            UUID courseBaseId, UUID organizationId);

    /**
     * Lists every active Course Cohort, of any status and Course Base.
     * @return active Course Cohorts
     */
    default List<CourseCohort> findAllByActiveTrue() {
        UUID organizationId = OrganizationScope.current();
        return organizationId == null ? findAllUnscopedByActiveTrue()
                : findAllByActiveTrueAndCourseBaseOrganizationId(organizationId);
    }

    /** Internal repository query used by the tenant-aware facade.
     *
     * @return matching rows
     */
    List<CourseCohort> findAllUnscopedByActiveTrue();

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param organizationId query argument
     * @return matching rows
     */
    List<CourseCohort> findAllByActiveTrueAndCourseBaseOrganizationId(UUID organizationId);

    /**
     * Lists cohorts that are currently active for a membership projection replay.
     * @param status status of the cohort
     * @return active cohorts with the given status
     */
    List<CourseCohort> findAllByActiveTrueAndStatus(CohortStatus status);

    /**
     * Lists active cohorts in one organization for a person-triggered membership replay.
     * @param status status of the cohort
     * @param organizationId owner organization
     * @return active cohorts with the given status in the organization
     */
    List<CourseCohort> findAllByActiveTrueAndStatusAndCourseBaseOrganizationId(
            CohortStatus status, UUID organizationId);

    /**
     * Finds an active Course Cohort by its invitation code.
     * @param invitationCode cohort invitation code handed to students
     * @return active Course Cohort if present
     */
    default Optional<CourseCohort> findByInvitationCodeAndActiveTrue(String invitationCode) {
        UUID organizationId = OrganizationScope.current();
        return organizationId == null ? findUnscopedByInvitationCodeAndActiveTrue(invitationCode)
                : findByInvitationCodeAndActiveTrueAndCourseBaseOrganizationId(invitationCode, organizationId);
    }

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param invitationCode query argument
     * @return matching rows
     */
    Optional<CourseCohort> findUnscopedByInvitationCodeAndActiveTrue(String invitationCode);

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param invitationCode query argument
     * @param organizationId query argument
     * @return matching rows
     */
    Optional<CourseCohort> findByInvitationCodeAndActiveTrueAndCourseBaseOrganizationId(
            String invitationCode, UUID organizationId);

    /**
     * Checks whether a Course Cohort is in the given lifecycle status.
     *
     * @param id Course Cohort identifier
     * @param status lifecycle status to look for
     * @return true when the cohort exists with that status
     */
    default boolean existsByIdAndStatus(UUID id, CohortStatus status) {
        UUID organizationId = OrganizationScope.current();
        return organizationId == null ? existsUnscopedByIdAndStatus(id, status)
                : existsByIdAndStatusAndCourseBaseOrganizationId(id, status, organizationId);
    }

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param id query argument
     * @param status query argument
     * @return matching rows
     */
    boolean existsUnscopedByIdAndStatus(UUID id, CohortStatus status);

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param id query argument
     * @param status query argument
     * @param organizationId query argument
     * @return matching rows
     */
    boolean existsByIdAndStatusAndCourseBaseOrganizationId(UUID id, CohortStatus status, UUID organizationId);

    /**
     * Reads one page of every non-deleted Course Cohort, regardless of status.
     * Used by the platform administrator selector, which is not tied to a
     * single user's assignments.
     *
     * @param pageable pagination parameters
     * @return page of active Course Cohorts
     */
    default Page<CourseCohort> findByActiveTrue(Pageable pageable) {
        UUID organizationId = OrganizationScope.current();
        return organizationId == null ? findUnscopedByActiveTrue(pageable)
                : findByActiveTrueAndCourseBaseOrganizationId(organizationId, pageable);
    }

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param pageable query argument
     * @return matching rows
     */
    @EntityGraph(attributePaths = "courseBase")
    Page<CourseCohort> findUnscopedByActiveTrue(Pageable pageable);

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param organizationId query argument
     * @param pageable query argument
     * @return matching rows
     */
    @EntityGraph(attributePaths = "courseBase")
    Page<CourseCohort> findByActiveTrueAndCourseBaseOrganizationId(UUID organizationId, Pageable pageable);

    /**
     * Reads one page of non-deleted Course Cohorts filtered by lifecycle status.
     *
     * @param status lifecycle status to keep
     * @param pageable pagination parameters
     * @return page of matching active Course Cohorts
     */
    default Page<CourseCohort> findByActiveTrueAndStatus(CohortStatus status, Pageable pageable) {
        UUID organizationId = OrganizationScope.current();
        return organizationId == null ? findUnscopedByActiveTrueAndStatus(status, pageable)
                : findByActiveTrueAndStatusAndCourseBaseOrganizationId(status, organizationId, pageable);
    }

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param status query argument
     * @param pageable query argument
     * @return matching rows
     */
    @EntityGraph(attributePaths = "courseBase")
    Page<CourseCohort> findUnscopedByActiveTrueAndStatus(CohortStatus status, Pageable pageable);

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param status query argument
     * @param organizationId query argument
     * @param pageable query argument
     * @return matching rows
     */
    @EntityGraph(attributePaths = "courseBase")
    Page<CourseCohort> findByActiveTrueAndStatusAndCourseBaseOrganizationId(
            CohortStatus status, UUID organizationId, Pageable pageable);

    /**
     * Reads one page of non-deleted Course Cohorts for admin, optionally filtered
     * by lifecycle status and search pattern.
     *
     * @param status optional lifecycle status to keep
     * @param searchPattern optional search pattern
     * @param pageable pagination parameters
     * @return page of matching active Course Cohorts
     */
    default Page<CourseCohort> findForAdmin(CohortStatus status, String searchPattern, Pageable pageable) {
        UUID organizationId = OrganizationScope.current();
        return findForAdminScoped(status, searchPattern, organizationId, pageable);
    }

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param status query argument
     * @param searchPattern query argument
     * @param organizationId query argument
     * @param pageable query argument
     * @return matching rows
     */
    @EntityGraph(attributePaths = "courseBase")
    @Query(value = """
        SELECT cc FROM CourseCohort cc
        JOIN cc.courseBase cb
        WHERE cc.active = true
          AND cb.active = true
          AND (cast(:organizationId as java.util.UUID) IS NULL OR cb.organizationId = :organizationId)
          AND (:status IS NULL OR cc.status = :status)
          AND (:searchPattern IS NULL
               OR lower(cb.name) LIKE :searchPattern
               OR lower(coalesce(cb.shortName, '')) LIKE :searchPattern
               OR lower(coalesce(cb.shortDescription, '')) LIKE :searchPattern
               OR lower(coalesce(cc.invitationCode, '')) LIKE :searchPattern)
        ORDER BY cc.startDate DESC, cc.createdDatetime DESC
        """,
        countQuery = """
        SELECT count(cc) FROM CourseCohort cc
        JOIN cc.courseBase cb
        WHERE cc.active = true
          AND cb.active = true
          AND (cast(:organizationId as java.util.UUID) IS NULL OR cb.organizationId = :organizationId)
          AND (:status IS NULL OR cc.status = :status)
          AND (:searchPattern IS NULL
               OR lower(cb.name) LIKE :searchPattern
               OR lower(coalesce(cb.shortName, '')) LIKE :searchPattern
               OR lower(coalesce(cb.shortDescription, '')) LIKE :searchPattern
               OR lower(coalesce(cc.invitationCode, '')) LIKE :searchPattern)
        """)
    Page<CourseCohort> findForAdminScoped(
            @Param("status") CohortStatus status,
            @Param("searchPattern") String searchPattern,
            @Param("organizationId") UUID organizationId,
            Pageable pageable);

    /**
     * Counts the non-deleted Course Cohorts per lifecycle status, only those
     * of the gateway organization when one is in scope.
     *
     * @return rows of status and count, only for the statuses that have cohorts
     */
    default List<Object[]> countActiveByStatus() {
        UUID organizationId = OrganizationScope.current();
        return organizationId == null ? countUnscopedActiveByStatus()
                : countActiveByStatusInOrganization(organizationId);
    }

    /** Internal repository query used by the tenant-aware facade.
     *
     * @return rows of status and count
     */
    @Query("SELECT c.status, count(c) FROM CourseCohort c WHERE c.active = true GROUP BY c.status")
    List<Object[]> countUnscopedActiveByStatus();

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param organizationId query argument
     * @return rows of status and count
     */
    @Query("SELECT c.status, count(c) FROM CourseCohort c WHERE c.active = true "
            + "AND c.courseBase.organizationId = :organizationId GROUP BY c.status")
    List<Object[]> countActiveByStatusInOrganization(@Param("organizationId") UUID organizationId);
}
