package ar.edu.utn.frc.tup.p4.reporting.services.access.impl;

import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.CourseOrganizationRegistrar;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Writes the course ownership the same way the Courses consumers do: the first
 * trusted owner wins and a later, different one is refused.
 */
@Service
@RequiredArgsConstructor
public class CourseOrganizationRegistrarImpl implements CourseOrganizationRegistrar {

    /** Maximum length of the course identifier column. */
    private static final int MAX_COURSE_ID_LENGTH = 64;

    /** Ownership associations of the courses the Backoffice knows. */
    private final CourseOrganizationRepository courseOrganizationRepository;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean register(String courseId, UUID organizationId) {
        final String sanitizedCourseId = courseId == null ? null : courseId.trim();
        if (sanitizedCourseId == null || sanitizedCourseId.isEmpty()
                || sanitizedCourseId.length() > MAX_COURSE_ID_LENGTH
                || organizationId == null) {
            return false;
        }
        courseOrganizationRepository.insertIfAbsent(sanitizedCourseId, organizationId);
        return courseOrganizationRepository.findById(sanitizedCourseId)
                .map(course -> organizationId.equals(course.getOrganizationId()))
                .orElse(false);
    }
}
