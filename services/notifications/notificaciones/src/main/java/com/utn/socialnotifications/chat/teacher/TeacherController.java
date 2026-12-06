package com.utn.socialnotifications.chat.teacher;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Teacher read endpoints (HU3/4, T06; L2/L3).
 *
 * <p>It lists the students the caller has taught, supporting filters by parent course (materia),
 * cohort/commission (grupo) and free-text/initial search by name (Santoro requirement).</p>
 */
@RestController
@RequestMapping("${app.chat.api-path:/api/notifications/chat}/teacher")
@RequirePermission(value = "notifications.teacher-panel.read", legacyRoles = {"PROFESSOR", "TEACHER", "ADMIN"})
@SuppressWarnings("PMD.CommentSize")
public class TeacherController {

    /** Default page size when the caller does not specify one. */
    public static final int DEFAULT_PAGE_SIZE = 20;

    /** Largest page a caller may ask for. */
    public static final int MAX_PAGE_SIZE = 100;

    /** Stable ordering for paginated student memberships. */
    private static final Sort DEFAULT_SORT = Sort.by(
            Sort.Order.desc("updatedAt"),
            Sort.Order.asc("courseId"),
            Sort.Order.asc("userId"));

    /** The only scope the story defines. */
    private static final String ALL_SCOPE = "all";

    /** Historical teacher-student link and student listing. */
    private final TeacherStudentRelationshipService relationship;

    /**
     * Creates the controller.
     *
     * @param relationshipService teacher-student relationship service.
     */
    public TeacherController(final TeacherStudentRelationshipService relationshipService) {
        this.relationship = relationshipService;
    }

    /**
     * Lists one page of students of courses the caller taught, optionally filtered by course, cohort
     * and search query.
     *
     * @param teacherId caller, from the gateway header.
     * @param organizationId caller's organization, from the gateway header; names are resolved in it.
     * @param query optional filters and paging.
     * @param response used to publish {@code X-Total-Count}.
     * @return matching students for the requested page with their linking course and details.
     */
    @GetMapping("/students")
    public List<TeacherStudentView> students(
            @RequestHeader(IdentityHeaders.USER_ID) final UUID teacherId,
            @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID, required = false) final UUID organizationId,
            @ParameterObject @ModelAttribute final TeacherStudentListQuery query,
            final HttpServletResponse response) {
        TeacherStudentListQuery filter = query == null
                ? new TeacherStudentListQuery(ALL_SCOPE, null, null, null, null, null) : query;
        final String scope = filter.scope() == null || filter.scope().isBlank() ? ALL_SCOPE : filter.scope();
        if (!ALL_SCOPE.equals(scope)) {
            throw new InvalidChatRequestException("scope", NotificationsErrorCode.VALIDATION_INVALID_VALUE,
                    Map.of("allowed", List.of(ALL_SCOPE)), "Only the 'all' scope is supported.");
        }
        final int pageNumber = filter.page() == null || filter.page() < 0 ? 0 : filter.page();
        final int pageSize = filter.size() == null || filter.size() < 1
                ? DEFAULT_PAGE_SIZE : Math.min(filter.size(), MAX_PAGE_SIZE);
        final Pageable pageable = PageRequest.of(pageNumber, pageSize, DEFAULT_SORT);
        final Page<TeacherStudentView> page = relationship.studentsOf(
                teacherId, filter.parentCourseId(), filter.courseId(), filter.q(), organizationId, pageable);
        response.setHeader("X-Total-Count", String.valueOf(page.getTotalElements()));
        return page.getContent();
    }

    /**
     * Lists the courses and cohorts taught by the caller.
     *
     * @param teacherId caller, from the gateway header.
     * @return list of courses with their cohort and parent course details.
     */
    @GetMapping("/courses")
    public List<TeacherCourseView> courses(@RequestHeader(IdentityHeaders.USER_ID) final UUID teacherId) {
        return relationship.coursesOf(teacherId);
    }
}
