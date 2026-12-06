package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Checks course ownership and rejects cross-organization events.
 */
@Component
@RequiredArgsConstructor
public class CourseOrganizationGuard {

    /** Maximum supported length of a course identifier. */
    private static final int MAX_COURSE_ID_LENGTH = 64;

    /** Course identifiers used by the Backoffice contracts. */
    private static final List<String> COURSE_FIELDS = List.of(
            "course_id", "course_cohort_id", "id_course", "courseId", "courseCohortId", "idCourse",
            "cohort_id", "cohortId");

    /** Stored associations learned from the Courses event stream. */
    private final CourseOrganizationRepository courseOrganizationRepository;

    /**
     * Establishes or validates a course organization association.
     *
     * @param courseId course identifier
     * @param organizationId trusted event organization
     * @return true if the association is new or already matches
     */
    @Transactional
    public boolean registerCourse(String courseId, UUID organizationId) {
        if (courseId == null || courseId.isBlank() || courseId.length() > MAX_COURSE_ID_LENGTH
                || organizationId == null) {
            return false;
        }
        courseOrganizationRepository.insertIfAbsent(courseId, organizationId);
        return courseOrganizationRepository.findById(courseId)
                .map(CourseOrganization::getOrganizationId)
                .filter(organizationId::equals)
                .isPresent();
    }

    /**
     * Checks in read-only mode whether the course already belongs elsewhere.
     *
     * @param courseId course identifier
     * @param organizationId trusted event organization
     * @return true only when stored ownership points to another organization
     */
    @Transactional(readOnly = true)
    public boolean isForeignCourse(String courseId, UUID organizationId) {
        if (courseId == null || courseId.isBlank() || organizationId == null) {
            return false;
        }
        return courseOrganizationRepository.findById(courseId.trim())
                .map(CourseOrganization::getOrganizationId)
                .filter(owner -> !organizationId.equals(owner))
                .isPresent();
    }

    /**
     * Validates a course reference when Courses has reported its owner.
     *
     * @param payload event payload
     * @param organizationId trusted event organization
     * @return true when the course is known and belongs to the event organization
     */
    @Transactional(readOnly = true)
    public boolean matchesKnownCourse(JsonNode payload, UUID organizationId) {
        String courseId = findCourseId(payload);
        return courseId == null || courseOrganizationRepository.findById(courseId)
                .map(CourseOrganization::getOrganizationId)
                .map(organizationId::equals)
                .orElse(false);
    }

    private String findCourseId(JsonNode node) {
        if (node == null) {
            return null;
        }
        if (node.isArray()) {
            return findCourseIdInArray(node);
        }
        if (!node.isObject()) {
            return null;
        }
        String courseId = findDirectCourseId(node);
        return courseId == null ? findNestedCourseId(node) : courseId;
    }

    private String findCourseIdInArray(JsonNode nodes) {
        for (JsonNode item : nodes) {
            String courseId = findCourseId(item);
            if (courseId != null) {
                return courseId;
            }
        }
        return null;
    }

    private String findDirectCourseId(JsonNode node) {
        for (String field : COURSE_FIELDS) {
            JsonNode value = node.get(field);
            if (value != null && value.isValueNode() && !value.asText().isBlank()) {
                return value.asText().trim();
            }
        }
        return null;
    }

    private String findNestedCourseId(JsonNode node) {
        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            String courseId = findCourseId(fields.next().getValue());
            if (courseId != null) {
                return courseId;
            }
        }
        return null;
    }
}
