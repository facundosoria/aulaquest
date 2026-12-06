package ar.edu.utn.frc.tup.p4.reporting.services.access;

import java.util.UUID;

/**
 * Registers which organization owns a course when the Backoffice learns it from
 * somewhere other than the Courses event stream.
 */
public interface CourseOrganizationRegistrar {

    /**
     * Stores the first owner of a course, in its own transaction.
     *
     * @param courseId course identifier
     * @param organizationId organization that owns the course
     * @return true when the course now belongs to that organization
     */
    boolean register(String courseId, UUID organizationId);
}
