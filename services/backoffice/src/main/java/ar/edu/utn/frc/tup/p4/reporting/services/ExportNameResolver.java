package ar.edu.utn.frc.tup.p4.reporting.services;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Port that tells how a student or a course is called, so the exports can show
 * names instead of identifiers. The reporting data holds only identifiers: the
 * names live in other services, behind adapters that are switched on by flags.
 */
public interface ExportNameResolver {

    /**
     * Looks up the names of several students in one call.
     *
     * @param studentIds identifiers of the students
     * @param organizationId organization of the export; the lookup asserts it
     * @return the known names by identifier; an unknown student is absent
     */
    Map<String, String> studentNames(Collection<String> studentIds, UUID organizationId);

    /**
     * Looks up the name of a course.
     *
     * @param courseId identifier of the course
     * @return the name, or empty when it is not known
     */
    Optional<String> courseName(String courseId);

    /**
     * Looks up the name of a course within an explicit organization.
     *
     * @param courseId identifier of the course
     * @param organizationId organization that owns the course
     * @return the name, or empty when the course is unknown or names are off
     */
    default Optional<String> courseName(String courseId, UUID organizationId) {
        return courseName(courseId);
    }

    /**
     * Looks up the names of several courses in one call.
     *
     * @param courseIds identifiers of the courses
     * @return the known names by identifier; an unknown course is absent
     */
    Map<String, String> courseNames(Collection<String> courseIds);
}
