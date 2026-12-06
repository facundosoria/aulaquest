package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * Internal mapping of course identifiers to the organization reported by Courses.
 */
@Repository
public interface CourseOrganizationRepository extends JpaRepository<CourseOrganization, String> {

    /**
     * Inserts the first trusted owner and tolerates concurrent registration.
     *
     * @param courseId course identifier
     * @param organizationId organization identifier
     * @return number of inserted rows
     */
    @Modifying
    @Query(value = "INSERT INTO reporting.course_organization (course_id, organization_id) "
            + "VALUES (:courseId, :organizationId) ON CONFLICT (course_id) DO NOTHING", nativeQuery = true)
    int insertIfAbsent(@Param("courseId") String courseId, @Param("organizationId") UUID organizationId);

    /**
     * Courses that Courses published events for under the organization.
     *
     * @param organizationId organization identifier
     * @return course identifiers in a stable order, possibly empty
     */
    @Query("SELECT c.courseId FROM CourseOrganization c WHERE c.organizationId = :organizationId "
            + "ORDER BY c.courseId")
    List<String> findCourseIdsByOrganizationId(@Param("organizationId") UUID organizationId);
}
