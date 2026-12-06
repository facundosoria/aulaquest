package ar.edu.utn.frc.tup.p4.shared.integration.courses.client;

import java.util.Optional;
import java.util.UUID;

/** Port for validating course membership through the Courses service. */
public interface CourseAccessClient {

    /**
     * Checks whether a professor is assigned to a course or cohort.
     *
     * @param professorId professor identifier
     * @param courseId course or cohort identifier
     * @param organizationId organization the course must belong to
     * @return {@code true} when Courses confirms the assignment
     */
    boolean belongsToProfessor(UUID professorId, UUID courseId, UUID organizationId);

    /**
     * Checks whether a user is an active PROFESSOR or GESTOR of a cohort.
     *
     * @param userId user identifier
     * @param courseCohortId course cohort identifier
     * @param organizationId organization the cohort must belong to
     * @return {@code true} when Courses confirms an editing role
     */
    default boolean isEditorOf(UUID userId, UUID courseCohortId, UUID organizationId) {
        throw new UnsupportedOperationException("Course editor lookup is not configured");
    }

    /**
     * Returns the teaching role of an active assignment.
     *
     * @param userId user identifier
     * @param courseCohortId course cohort identifier
     * @param organizationId organization the cohort must belong to
     * @return the role of the active assignment, or empty when there is none
     */
    default Optional<String> activeTeachingRole(UUID userId, UUID courseCohortId, UUID organizationId) {
        throw new UnsupportedOperationException("Course teaching role lookup is not configured");
    }

    /**
     * Checks whether a student is enrolled in a course or cohort.
     *
     * @param studentId student identifier
     * @param courseId course or cohort identifier
     * @param organizationId organization the course must belong to
     * @return {@code true} when Courses confirms the enrollment
     */
    default boolean belongsToStudent(UUID studentId, UUID courseId, UUID organizationId) {
        throw new UnsupportedOperationException("Student course membership is not configured");
    }

    /**
     * Checks whether a course cohort exists in an organization.
     *
     * @param courseId course or cohort identifier
     * @param organizationId organization the course must belong to
     * @return {@code true} when Courses finds the cohort in that organization
     */
    default boolean belongsToOrganization(UUID courseId, UUID organizationId) {
        throw new UnsupportedOperationException("Course organization lookup is not configured");
    }

    /**
     * Checks whether a course cohort has an active Git organization configured.
     * @param courseCohortId course cohort identifier
     * @param organizationId owning organization identifier
     * @return true when Courses confirms a configured Git organization
     */
    default boolean hasGitOrganization(UUID courseCohortId, UUID organizationId) {
        throw new UnsupportedOperationException("Course Git configuration lookup is not configured");
    }
}
