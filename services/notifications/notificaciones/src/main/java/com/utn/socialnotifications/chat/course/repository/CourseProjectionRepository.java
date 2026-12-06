package com.utn.socialnotifications.chat.course.repository;

import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Local course states.
 */
public interface CourseProjectionRepository extends JpaRepository<CourseProjection, UUID> {

    /**
     * Lists the courses in one state.
     *
     * @param status state to match.
     * @return courses in that state.
     */
    List<CourseProjection> findByStatus(CourseStatus status);

    /**
     * Lists the courses in one state owned by an organization.
     *
     * @param status state to match.
     * @param organizationId owner organization.
     * @return courses in that state and organization.
     */
    List<CourseProjection> findByStatusAndOrganizationId(CourseStatus status, UUID organizationId);

    /**
     * Lists the cohorts/commissions belonging to a parent course.
     *
     * @param parentCourseId parent course identifier.
     * @return cohorts of that parent course.
     */
    List<CourseProjection> findByParentCourseId(UUID parentCourseId);

    /**
     * Lists the cohorts/commissions belonging to a parent course in a given state.
     *
     * @param parentCourseId parent course identifier.
     * @param status state to match.
     * @return cohorts matching the criteria.
     */
    List<CourseProjection> findByParentCourseIdAndStatus(UUID parentCourseId, CourseStatus status);
}
