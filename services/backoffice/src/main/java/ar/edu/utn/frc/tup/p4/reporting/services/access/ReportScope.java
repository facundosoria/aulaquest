package ar.edu.utn.frc.tup.p4.reporting.services.access;

import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.UUID;

/**
 * Data scope a report may read for a caller's role and organization.
 */
@Getter
@EqualsAndHashCode
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class ReportScope {

    /** True for the whole platform, false for a single course. */
    private final boolean allCourses;

    /** Course the scope is limited to, or null for the whole platform. */
    private final String courseId;

    /** Organization the scope is limited to, or null for the platform. */
    private final UUID organizationId;

    /**
     * Creates the platform-wide scope, reserved to ADMIN.
     *
     * @return the scope covering every course
     */
    public static ReportScope all() {
        return new ReportScope(true, null, null);
    }

    /**
     * Creates a scope covering every report resource in one organization.
     *
     * @param organizationId organization UUID
     * @return the organization scope
     */
    public static ReportScope forOrganization(UUID organizationId) {
        if (organizationId == null) {
            throw new IllegalArgumentException("organizationId must not be null");
        }
        return new ReportScope(true, null, organizationId);
    }

    /**
     * Creates a scope limited to one course.
     *
     * @param courseId course identifier, not blank
     * @return the scope covering only that course
     * @throws IllegalArgumentException when the course id is null or blank
     */
    public static ReportScope ofCourse(String courseId) {
        if (courseId == null || courseId.isBlank()) {
            throw new IllegalArgumentException("courseId must not be blank");
        }
        return new ReportScope(false, courseId, null);
    }

    /**
     * Creates a scope limited to one course within an organization.
     *
     * @param courseId course identifier, not blank
     * @param organizationId organization UUID
     * @return the course scope
     */
    public static ReportScope forCourse(String courseId, UUID organizationId) {
        if (organizationId == null) {
            throw new IllegalArgumentException("organizationId must not be null");
        }
        if (courseId == null || courseId.isBlank()) {
            throw new IllegalArgumentException("courseId must not be blank");
        }
        return new ReportScope(false, courseId, organizationId);
    }
}
