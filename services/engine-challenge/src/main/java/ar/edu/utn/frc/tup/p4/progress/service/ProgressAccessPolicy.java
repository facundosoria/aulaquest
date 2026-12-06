package ar.edu.utn.frc.tup.p4.progress.service;

import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import java.util.Collection;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Qualifier;

/** Applies progress-specific role precedence and course access checks. */
@SuppressWarnings("PMD.CommentSize")
public class ProgressAccessPolicy {
    /** Role of a student, who only reads their own progress. */
    private static final String ROLE_STUDENT = "ROLE_STUDENT";
    /** Role of a professor, who reads the progress of the courses they teach. */
    private static final String ROLE_PROFESSOR = "ROLE_PROFESSOR";
    /** Role of a course manager, who reviews a course exactly like a professor. */
    private static final String ROLE_GESTOR = "ROLE_GESTOR";
    /** Role of an administrator, exempt from the course assignment check but not from the organization one. */
    private static final String ROLE_ADMIN = "ROLE_ADMIN";
    /** Courses operation used for professor course-context access. */
    private final CourseAccessClient courseAccessClient;
    /** Enables student-course enrollment validation after the Courses route is deployed. */
    private final boolean studentCourseCheckEnabled;

    /**
     * Creates the access policy.
     *
     * <p>The check defaults to disabled so deployments remain available until Courses exposes its route.
     * While disabled, student progress remains compatible with the prior behavior and does not validate enrollment.
     *
     * @param client Courses membership port
     * @param checkEnabled whether student-course enrollment must be validated
     */
    public ProgressAccessPolicy(
            @Qualifier("readCourseAccessClient") CourseAccessClient client,
            @Value("${app.progress.student-course-check.enabled:false}") boolean checkEnabled) {
        this.courseAccessClient = client;
        this.studentCourseCheckEnabled = checkEnabled;
    }

    /**
     * Resolves the student visible to a progress or history request.
     * Evaluates roles in order of privilege: ADMIN first, then PROFESSOR / GESTOR, then STUDENT.
     *
     * @param requesterId authenticated requester
     * @param roles authenticated roles in their original collection
     * @param organizationId requester's organization, which the course must belong to
     * @param courseId course context requested
     * @param targetStudentId optional target student
     * @return the effective student identifier
     */
    public UUID resolveStudent(UUID requesterId, Collection<String> roles, UUID organizationId, UUID courseId,
            UUID targetStudentId) {
        if (hasRole(roles, ROLE_ADMIN)) {
            return targetStudentId != null ? targetStudentId : requesterId;
        }
        if (hasRole(roles, ROLE_PROFESSOR) || hasRole(roles, ROLE_GESTOR)) {
            return staffTarget(requesterId, organizationId, courseId, targetStudentId);
        }
        if (hasRole(roles, ROLE_STUDENT)) {
            return studentTarget(requesterId, organizationId, courseId, targetStudentId);
        }
        throw new CourseAccessDeniedException("User role is not authorized to query progress");
    }

    /**
     * Validates that the requester has course access for professor, course manager or admin review.
     * An administrator skips the assignment, but a course of another organization does not exist for them.
     *
     * @param requesterId authenticated requester
     * @param roles authenticated roles
     * @param organizationId requester's organization, which the course must belong to
     * @param courseId course context requested
     */
    public void validateCourseAccess(UUID requesterId, Collection<String> roles, UUID organizationId,
            UUID courseId) {
        if (hasRole(roles, ROLE_ADMIN)) {
            if (!courseAccessClient.belongsToOrganization(courseId, organizationId)) {
                throw new CourseNotFoundException("Course does not exist in the requester's organization");
            }
            return;
        }
        if (hasRole(roles, ROLE_PROFESSOR) || hasRole(roles, ROLE_GESTOR)) {
            if (!courseAccessClient.belongsToProfessor(requesterId, courseId, organizationId)) {
                throw new CourseAccessDeniedException("Professor is not assigned to the requested course");
            }
            return;
        }
        throw new CourseAccessDeniedException("User role is not authorized to query course attempts");
    }

    /**
     * Validates that a service may read a course. A service has no person to check against the
     * course assignment, so it follows the rule an administrator follows: the course must belong to
     * the caller's organization, and a course of another organization does not exist for it.
     *
     * @param organizationId caller's organization, which the course must belong to
     * @param courseId course context requested
     */
    public void validateServiceCourseAccess(UUID organizationId, UUID courseId) {
        if (!courseAccessClient.belongsToOrganization(courseId, organizationId)) {
            throw new CourseNotFoundException("Course does not exist in the caller's organization");
        }
    }

    private boolean hasRole(Collection<String> roles, String role) {
        return roles != null && roles.contains(role);
    }

    private UUID studentTarget(UUID requesterId, UUID organizationId, UUID courseId, UUID targetStudentId) {
        if (targetStudentId != null && !targetStudentId.equals(requesterId)) {
            throw new CourseAccessDeniedException("Student is not authorized to query other students");
        }
        if (studentCourseCheckEnabled && courseId != null
                && !courseAccessClient.belongsToStudent(requesterId, courseId, organizationId)) {
            throw new CourseAccessDeniedException("Student is not enrolled in the requested course");
        }
        return requesterId;
    }

    private UUID staffTarget(UUID requesterId, UUID organizationId, UUID courseId, UUID targetStudentId) {
        if (courseId == null) {
            // Without it the assignment check would call Courses with an empty cohort id and answer 503.
            throw ValidationException.required("The course context is required for professor queries", "courseId");
        }
        if (!courseAccessClient.belongsToProfessor(requesterId, courseId, organizationId)) {
            throw new CourseAccessDeniedException("Professor is not assigned to the requested course");
        }
        if (targetStudentId == null) {
            throw new CourseAccessDeniedException("Student id must be provided for professor queries");
        }
        return targetStudentId;
    }
}
