package ar.edu.utn.frc.tup.p4.reporting.consumers;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Resolves ownership independently of enrollment partition keys.
 * Non-enrollment paths retain their existing key contracts.
 */
@Component
@NoArgsConstructor
public class CourseEventIdentityResolver {

    /** Validated enrollment event published by Courses. */
    private static final String STUDENT_ENROLLED = "STUDENT_ENROLLED";

    /** Enrollment withdrawal event published by Courses. */
    private static final String STUDENT_UNENROLLED = "STUDENT_UNENROLLED";

    /** Canonical enrollment identity field, also used as its Kafka key. */
    private static final String ENROLLMENT_FIELD = "enrollment_id";

    /** Canonical cohort identity field used by the reporting read model. */
    private static final String COHORT_FIELD = "course_cohort_id";

    /** Legacy field that the roster parser reads before the canonical cohort. */
    private static final String PRIORITY_COHORT_ALIAS = "courseCohortId";

    /** Safe failure detail that never includes raw identifiers or payloads. */
    private static final String INVALID_FIELDS =
            "Enrollment identity requires textual nonblank enrollment_id and course_cohort_id";

    /**
     * Resolves the course of an event before ownership; throws on a bad identity.
     * @param eventType declared event type
     * @param recordKey producer's unchanged Kafka partition key
     * @param payload event payload
     * @return payload cohort for enrollment events, otherwise the existing key
     */
    public String resolve(String eventType, String recordKey, JsonNode payload) {
        if (!STUDENT_ENROLLED.equals(eventType) && !STUDENT_UNENROLLED.equals(eventType)) {
            return recordKey;
        }
        if (payload == null || !payload.isObject()) {
            throw new IllegalArgumentException(INVALID_FIELDS);
        }
        String enrollmentId = requiredText(payload.get(ENROLLMENT_FIELD));
        String cohortId = requiredText(payload.get(COHORT_FIELD));
        validateProjectionAlias(payload, cohortId);
        if (!enrollmentId.equals(recordKey)) {
            throw new IllegalArgumentException("Enrollment record key does not match enrollment_id");
        }
        if (enrollmentId.equals(cohortId)) {
            throw new IllegalArgumentException("Enrollment identity must differ from course_cohort_id");
        }
        return cohortId;
    }

    /** Reads a canonical identity without coercion or generic-field fallback.
     * @param value canonical JSON field
     * @return nonblank textual identity
     */
    private String requiredText(JsonNode value) {
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            throw new IllegalArgumentException(INVALID_FIELDS);
        }
        String text = value.textValue();
        if (!text.equals(text.trim()) || !text.equals(text.strip())) {
            throw new IllegalArgumentException(INVALID_FIELDS);
        }
        return text;
    }

    /** Prevents the roster projection from selecting a different cohort.
     * Generic course fields read after the canonical cohort cannot override it.
     * @param payload enrollment event payload
     * @param cohortId validated canonical cohort
     */
    private void validateProjectionAlias(JsonNode payload, String cohortId) {
        if (payload.has(PRIORITY_COHORT_ALIAS)) {
            JsonNode alias = payload.get(PRIORITY_COHORT_ALIAS);
            if (!alias.isTextual() || !cohortId.equals(alias.textValue())) {
                throw new IllegalArgumentException("Enrollment courseCohortId must match canonical course_cohort_id");
            }
        }
    }
}
