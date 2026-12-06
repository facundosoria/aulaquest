package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data repository for Course Cohort Professor assignments.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface CourseCohortProfessorRepository extends JpaRepository<CourseCohortProfessor, UUID> {

    /**
     * Finds active professor assignments with cohorts and courses.
     *
     * @param professorId external professor identifier
     * @param status optional cohort lifecycle status filter
     * @param pageable pagination parameters
     * @return paginated active assignments
     */
    default Page<CourseCohortProfessor> findByProfessorIdAndStatus(
            UUID professorId, CohortStatus status, Pageable pageable) {
        return findByProfessorIdAndStatusAndSearch(professorId, status, null, pageable);
    }

    /**
     * Finds active professor assignments with cohorts and courses matching a search pattern.
     *
     * @param professorId external professor identifier
     * @param status optional cohort lifecycle status filter
     * @param searchPattern optional search pattern
     * @param pageable pagination parameters
     * @return paginated active assignments
     */
    default Page<CourseCohortProfessor> findByProfessorIdAndStatusAndSearch(
            UUID professorId, CohortStatus status, String searchPattern, Pageable pageable) {
        return findByProfessorIdAndStatusAndSearchScoped(professorId, status, searchPattern,
                OrganizationScope.current(), pageable);
    }

    /** Internal query for assignments visible to the active organization.
     * @param professorId external professor identifier
     * @param status optional cohort lifecycle status
     * @param searchPattern optional search pattern
     * @param organizationId active organization, or null outside a request
     * @param pageable pagination parameters
     * @return matching assignments
     */
    @Query(value = """
        SELECT p FROM CourseCohortProfessor p
        JOIN FETCH p.courseCohort cc
        JOIN FETCH cc.courseBase cb
        WHERE p.professorId = :professorId
          AND p.active = true
          AND cc.active = true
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
        SELECT count(p) FROM CourseCohortProfessor p
        JOIN p.courseCohort cc
        JOIN cc.courseBase cb
        WHERE p.professorId = :professorId
          AND p.active = true
          AND cc.active = true
          AND cb.active = true
          AND (cast(:organizationId as java.util.UUID) IS NULL OR cb.organizationId = :organizationId)
          AND (:status IS NULL OR cc.status = :status)
          AND (:searchPattern IS NULL
               OR lower(cb.name) LIKE :searchPattern
               OR lower(coalesce(cb.shortName, '')) LIKE :searchPattern
               OR lower(coalesce(cb.shortDescription, '')) LIKE :searchPattern
               OR lower(coalesce(cc.invitationCode, '')) LIKE :searchPattern)
        """)
    Page<CourseCohortProfessor> findByProfessorIdAndStatusAndSearchScoped(
            @Param("professorId") UUID professorId,
            @Param("status") CohortStatus status,
            @Param("searchPattern") String searchPattern,
            @Param("organizationId") UUID organizationId,
            Pageable pageable);

    /**
     * Finds a professor's active assignment in a Course Cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @param professorId external professor identifier
     * @return active assignment if present
     */
    Optional<CourseCohortProfessor> findFirstByCourseCohortIdAndProfessorIdAndActiveTrue(
            UUID courseCohortId, UUID professorId);

    /**
     * Checks whether a professor holds one of the given roles in a cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @param professorId external professor identifier
     * @param roles accepted assignment roles
     * @return true when an active assignment with one of those roles exists
     */
    boolean existsByCourseCohortIdAndProfessorIdAndRoleInAndActiveTrue(
            UUID courseCohortId, UUID professorId, Collection<CohortProfessorRole> roles);

    /**
     * Checks whether a professor holds any active assignment in a cohort,
     * regardless of role, granting read access including read-only professors.
     * @param courseCohortId Course Cohort identifier
     * @param professorId external professor identifier
     * @return true when an active assignment of any role exists
     */
    boolean existsByCourseCohortIdAndProfessorIdAndActiveTrue(
            UUID courseCohortId, UUID professorId);

    /**
     * Narrows a set of cohorts to those the professor is an active staff member of.
     * @param professorId external professor identifier
     * @param courseCohortIds cohorts to check; must not be empty
     * @return the ids among them with an active assignment of any role
     */
    @Query("SELECT p.courseCohort.id FROM CourseCohortProfessor p "
            + "WHERE p.professorId = :professorId AND p.active = true AND p.courseCohort.id IN :courseCohortIds")
    List<UUID> findCohortIdsTaughtBy(@Param("professorId") UUID professorId,
            @Param("courseCohortIds") Collection<UUID> courseCohortIds);

    /**
     * Checks whether a professor is already assigned to a cohort, active or not.
     *
     * @param courseCohortId Course Cohort identifier
     * @param professorId external professor identifier
     * @return true when an assignment already exists for the pair
     */
    boolean existsByCourseCohortIdAndProfessorId(UUID courseCohortId, UUID professorId);

    /**
     * Lists the professors of a cohort that hold one of the given roles.
     *
     * @param courseCohortId Course Cohort identifier
     * @param roles accepted assignment roles
     * @return active assignments with one of those roles
     */
    List<CourseCohortProfessor> findByCourseCohortIdAndRoleInAndActiveTrue(
            UUID courseCohortId, Collection<CohortProfessorRole> roles);

    /**
     * Lists the active professor assignments of a cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @param pageable pagination parameters
     * @return paginated active assignments of the cohort
     */
    Page<CourseCohortProfessor> findByCourseCohortIdAndActiveTrue(UUID courseCohortId, Pageable pageable);

    /**
     * Lists all active professor assignments of a cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @return list of active assignments of the cohort
     */
    List<CourseCohortProfessor> findByCourseCohortIdAndActiveTrue(UUID courseCohortId);

    /**
     * Finds a professor assignment by its primary key and cohort.
     *
     * @param id assignment primary key
     * @param courseCohortId Course Cohort identifier
     * @return assignment if found
     */
    Optional<CourseCohortProfessor> findByIdAndCourseCohortId(UUID id, UUID courseCohortId);

    /**
     * Finds any professor assignment for an external professor in a cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @param professorId external professor identifier
     * @return assignment if found
     */
    Optional<CourseCohortProfessor> findFirstByCourseCohortIdAndProfessorId(UUID courseCohortId, UUID professorId);

    /**
     * Counts active professors holding one of the given roles in a cohort.
     *
     * @param courseCohortId Course Cohort identifier
     * @param roles accepted cohort professor roles
     * @return count of matching active assignments
     */
    long countByCourseCohortIdAndRoleInAndActiveTrue(UUID courseCohortId, Collection<CohortProfessorRole> roles);

    /**
     * Counts the professors with an active assignment in a cohort, of any role.
     *
     * @param courseCohortId Course Cohort identifier
     * @return number of distinct professors
     */
    @Query("""
        SELECT count(DISTINCT p.professorId) FROM CourseCohortProfessor p
        WHERE p.courseCohort.id = :courseCohortId
          AND p.active = true
        """)
    long countActiveProfessors(@Param("courseCohortId") UUID courseCohortId);

    /**
     * Counts the professors with an active assignment in any non-deleted cohort,
     * only those of the gateway organization when one is in scope.
     *
     * @return number of distinct professors
     */
    default long countAllActiveProfessors() {
        return countAllActiveProfessorsScoped(OrganizationScope.current());
    }

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param organizationId query argument
     * @return number of distinct professors
     */
    @Query("""
        SELECT count(DISTINCT p.professorId) FROM CourseCohortProfessor p
        WHERE p.courseCohort.active = true
          AND p.active = true
          AND (cast(:organizationId as java.util.UUID) IS NULL
               OR p.courseCohort.courseBase.organizationId = :organizationId)
        """)
    long countAllActiveProfessorsScoped(@Param("organizationId") UUID organizationId);

    /**
     * Lists active cohorts where a professor holds an active assignment with one of the given roles.
     *
     * @param professorId external professor identifier
     * @param roles accepted assignment roles
     * @param status cohort lifecycle status filter
     * @param organizationId active organization filter, or null outside a request
     * @return distinct active cohorts matching the filters
     */
    @Query("""
        SELECT DISTINCT p.courseCohort FROM CourseCohortProfessor p
        WHERE p.professorId = :professorId
          AND p.active = true
          AND p.role IN :roles
          AND p.courseCohort.active = true
          AND p.courseCohort.status = :status
          AND (cast(:organizationId as java.util.UUID) IS NULL
               OR p.courseCohort.courseBase.organizationId = :organizationId)
        """)
    List<CourseCohort> findActiveCohortsByProfessorIdAndRoles(
            @Param("professorId") UUID professorId,
            @Param("roles") Collection<CohortProfessorRole> roles,
            @Param("status") CohortStatus status,
            @Param("organizationId") UUID organizationId);
}
