package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CourseSection;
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
 * Spring Data repository for Course Section entities.
 */
@Repository
public interface CourseSectionRepository extends JpaRepository<CourseSection, UUID> {

    /**
     * Retrieves a page of active sections of a cohort ordered by position.
     *
     * @param courseCohortId Course Cohort identifier
     * @param pageable pagination parameters
     * @return paginated active sections ordered by their position
     */
    Page<CourseSection> findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(
            UUID courseCohortId, Pageable pageable);

    /**
     * Retrieves every active section of a cohort ordered by position.
     *
     * @param courseCohortId Course Cohort identifier
     * @return active sections ordered by their position
     */
    List<CourseSection> findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(UUID courseCohortId);

    /**
     * Finds an active section by its identifier, within the caller's organization
     * when the request carries one: a section of another tenant is absent, so the
     * caller gets the same 404 as for a cohort of another tenant.
     *
     * @param id Course Section identifier
     * @return active section if present
     */
    default Optional<CourseSection> findByIdAndActiveTrue(UUID id) {
        UUID organizationId = OrganizationScope.current();
        return organizationId == null ? findUnscopedByIdAndActiveTrue(id)
                : findByIdAndActiveTrueAndCourseCohortCourseBaseOrganizationId(id, organizationId);
    }

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param id query argument
     * @return matching rows
     */
    Optional<CourseSection> findUnscopedByIdAndActiveTrue(UUID id);

    /** Internal repository query used by the tenant-aware facade.
     *
     * @param id query argument
     * @param organizationId query argument
     * @return matching rows
     */
    Optional<CourseSection> findByIdAndActiveTrueAndCourseCohortCourseBaseOrganizationId(
            UUID id, UUID organizationId);

    /**
     * Returns the highest position used by the active sections of a cohort, or
     * {@code -1} when the cohort has no active sections yet.
     *
     * @param courseCohortId Course Cohort identifier
     * @return highest order index among active sections, or -1 when none
     */
    @Query("""
        SELECT COALESCE(MAX(s.orderIndex), -1)
        FROM CourseSection s
        WHERE s.courseCohort.id = :courseCohortId AND s.active = true
        """)
    int findMaxOrderIndex(@Param("courseCohortId") UUID courseCohortId);

    /**
     * Counts the active activities of each of the given sections in a single
     * query, avoiding one lookup per section.
     *
     * @param sectionIds section identifiers to count activities for
     * @return rows of {@code [sectionId, activeActivityCount]}
     */
    @Query(value = """
        SELECT CAST(ca.course_section_id AS VARCHAR), COUNT(*)
        FROM course_activity ca
        WHERE ca.course_section_id IN (:sectionIds) AND ca.is_active = true
        GROUP BY ca.course_section_id
        """, nativeQuery = true)
    List<Object[]> countActiveActivitiesBySectionIds(
            @Param("sectionIds") Collection<UUID> sectionIds);
}
