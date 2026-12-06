package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.configs.names.ExportNameClients;
import ar.edu.utn.frc.tup.p4.reporting.configs.names.ExportNamesClientConfig;
import ar.edu.utn.frc.tup.p4.reporting.configs.names.ExportNamesProperties;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Names for the exports from Users (students, authors) and Courses (#254),
 * on with reporting.export.names-enabled. It never fails an export: what a
 * peer cannot answer keeps its neutral label. The logs carry statuses and
 * counts, never an id or a name.
 */
@Primary
@Component
@ConditionalOnProperty(name = ExportNamesClientConfig.ENABLED_PROPERTY, havingValue = "true")
public class DirectoryExportNameResolver implements ExportNameResolver {

    /** Names of students and authors in users-service. */
    private final UserDirectoryNameLookup users;

    /** Names of courses in course-service. */
    private final CohortCourseNameLookup courses;

    /**
     * Creates the resolver over the two clients.
     *
     * @param clients clients of users-service and course-service
     * @param properties paths, scopes and batch size of the lookup
     * @param courseOrganizationRepository organization each course is registered under
     */
    public DirectoryExportNameResolver(final ExportNameClients clients, final ExportNamesProperties properties,
                                       final CourseOrganizationRepository courseOrganizationRepository) {
        this.users = new UserDirectoryNameLookup(clients, properties);
        this.courses = new CohortCourseNameLookup(clients, properties, courseOrganizationRepository);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Map<String, String> studentNames(final Collection<String> studentIds, final UUID organizationId) {
        return users.namesOf(studentIds, organizationId);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<String> courseName(final String courseId) {
        if (courseId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(courses.namesOf(List.of(courseId)).get(courseId));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<String> courseName(final String courseId, final UUID organizationId) {
        if (courseId == null || organizationId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(courses.namesOf(List.of(courseId), organizationId).get(courseId));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Map<String, String> courseNames(final Collection<String> courseIds) {
        return courses.namesOf(courseIds);
    }
}
