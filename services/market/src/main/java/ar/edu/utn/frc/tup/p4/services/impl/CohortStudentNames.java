package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.CohortStudent;
import ar.edu.utn.frc.tup.p4.models.CohortStudentRoster;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Display names of the students of a course, read from the cached Cursos
 * roster the same way the goal contributors resolve them. A Cursos that does
 * not answer leaves every name unresolved instead of failing the read.
 */
@Component
@RequiredArgsConstructor
public class CohortStudentNames {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(CohortStudentNames.class);

    /** Cursos client, whose roster goes through {@code CohortRosterCache}. */
    private final CourseCohortClient courseCohortClient;

    /**
     * Indexes the display names of the course roster by student id.
     *
     * @param organizationId organization of the course
     * @param courseId course cohort identifier
     * @return names by student id; empty when Cursos gave no roster, and a
     *         student without a name maps to {@code null}
     */
    public Map<String, String> of(UUID organizationId, String courseId) {
        CohortStudentRoster roster;
        try {
            roster = courseCohortClient.listCohortStudents(organizationId, courseId);
        } catch (CourseServiceUnavailableException e) {
            LOGGER.warn("Cursos gave no student list for course {}; display names are not available", courseId);
            return Map.of();
        }
        Map<String, String> names = new HashMap<>();
        if (roster != null && roster.available() && roster.students() != null) {
            for (CohortStudent student : roster.students()) {
                names.putIfAbsent(student.studentId(), student.displayName());
            }
        }
        return names;
    }
}
