package ar.edu.utn.frc.tup.p4.reporting.consumers;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Regression coverage for event-specific ownership identities. */
@Tag("unit")
@DisplayName("Course event ownership identity resolver")
class CourseEventIdentityResolverTest {

    /** JSON reader for payload fixtures. */
    private static final ObjectMapper JSON = new ObjectMapper();

    /** Enrollment partition key intentionally different from its cohort. */
    private static final String ENROLLMENT_ID = "02f49488-634e-461b-b986-de4127583823";

    /** Cohort identity published in the enrollment payload. */
    private static final String COHORT_ID = "ae5f644b-d588-4ccc-bf8a-306a198f3632";

    /** Pure resolver under test. */
    private final CourseEventIdentityResolver resolver = new CourseEventIdentityResolver();

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT_ENROLLED", "STUDENT_UNENROLLED"})
    @DisplayName("Enrollment events resolve their payload cohort instead of the partition key")
    void resolve_enrollmentEvent_returnsPayloadCohort(String eventType) throws JsonProcessingException {
        // GIVEN
        JsonNode payload = payload("\"" + ENROLLMENT_ID + "\"", "\"" + COHORT_ID + "\"");

        // WHEN
        String courseId = resolver.resolve(eventType, ENROLLMENT_ID, payload);

        // THEN
        assertThat(courseId).isEqualTo(COHORT_ID).isNotEqualTo(ENROLLMENT_ID);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "different-enrollment"})
    @DisplayName("Enrollment events reject a partition key that does not match enrollment_id")
    void resolve_wrongEnrollmentKey_rejectsIdentity(String key) throws JsonProcessingException {
        // GIVEN
        JsonNode payload = payload("\"" + ENROLLMENT_ID + "\"", "\"" + COHORT_ID + "\"");

        // WHEN
        // THEN
        assertThatThrownBy(() -> resolver.resolve("STUDENT_ENROLLED", key, payload))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Enrollment record key does not match enrollment_id");
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "\"\"", "\" \"", "123", "true", "[]", "{}"})
    @DisplayName("Nontextual or blank cohort identifiers never fall back to the enrollment key")
    void resolve_invalidCohort_rejectsIdentity(String cohortJson) throws JsonProcessingException {
        // GIVEN
        JsonNode payload = payload("\"" + ENROLLMENT_ID + "\"", cohortJson);

        // WHEN
        // THEN
        assertThatThrownBy(() -> resolver.resolve("STUDENT_ENROLLED", ENROLLMENT_ID, payload))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Enrollment identity requires textual nonblank enrollment_id and course_cohort_id");
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "\"\"", "\" \"", "123", "true", "[]", "{}"})
    @DisplayName("Nontextual or blank enrollment identifiers are rejected")
    void resolve_invalidEnrollment_rejectsIdentity(String enrollmentJson) throws JsonProcessingException {
        // GIVEN
        JsonNode payload = payload(enrollmentJson, "\"" + COHORT_ID + "\"");

        // WHEN
        // THEN
        assertThatThrownBy(() -> resolver.resolve("STUDENT_UNENROLLED", ENROLLMENT_ID, payload))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Enrollment identity requires textual nonblank enrollment_id and course_cohort_id");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"course_cohort_id\":\"cohort\"}", "{\"enrollment_id\":\"enrollment\"}",
            "{\"enrollmentId\":\"enrollment\",\"courseCohortId\":\"cohort\"}", "null", "[]", "123", "\"text\""})
    @DisplayName("Missing canonical fields and nonobject payloads are rejected")
    void resolve_missingCanonicalIdentity_rejectsIdentity(String json) throws JsonProcessingException {
        // GIVEN
        JsonNode payload = JSON.readTree(json);

        // WHEN
        // THEN
        assertThatThrownBy(() -> resolver.resolve("STUDENT_ENROLLED", ENROLLMENT_ID, payload))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Enrollment identity requires textual nonblank enrollment_id and course_cohort_id");
    }

    @Test
    @DisplayName("A null enrollment payload is rejected")
    void resolve_nullPayload_rejectsIdentity() {
        // GIVEN
        JsonNode payload = null;

        // WHEN
        // THEN
        assertThatThrownBy(() -> resolver.resolve("STUDENT_ENROLLED", ENROLLMENT_ID, payload))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Enrollment identity requires textual nonblank enrollment_id and course_cohort_id");
    }

    @Test
    @DisplayName("An enrollment cannot identify itself as its cohort")
    void resolve_enrollmentEqualsCohort_rejectsIdentity() throws JsonProcessingException {
        // GIVEN
        JsonNode payload = payload("\"" + ENROLLMENT_ID + "\"", "\"" + ENROLLMENT_ID + "\"");

        // WHEN
        // THEN
        assertThatThrownBy(() -> resolver.resolve("STUDENT_ENROLLED", ENROLLMENT_ID, payload))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Enrollment identity must differ from course_cohort_id");
    }

    @Test
    @DisplayName("Unrelated generic identifiers cannot override the canonical cohort")
    void resolve_unrelatedGenericIds_returnsCanonicalCohort() throws JsonProcessingException {
        // GIVEN
        JsonNode payload = JSON.readTree("{\"enrollment_id\":\"" + ENROLLMENT_ID
                + "\",\"course_cohort_id\":\"" + COHORT_ID
                + "\",\"course_id\":\"another-course\",\"courseId\":\"base-course\","
                + "\"id_course\":\"legacy-course\",\"id\":\"another-id\"}");

        // WHEN
        String courseId = resolver.resolve("STUDENT_ENROLLED", ENROLLMENT_ID, payload);

        // THEN
        assertThat(courseId).isEqualTo(COHORT_ID);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"different-cohort\"", "123", "true", "null", "\"\"", "\" \"", "[]", "{}"})
    @DisplayName("A malformed or conflicting projection-priority cohort alias is rejected")
    void resolve_conflictingProjectionAlias_rejectsIdentity(String aliasJson) throws JsonProcessingException {
        // GIVEN
        ObjectNode payload = (ObjectNode) payload("\"" + ENROLLMENT_ID + "\"", "\"" + COHORT_ID + "\"");
        payload.set("courseCohortId", JSON.readTree(aliasJson));

        // WHEN
        // THEN
        assertThatThrownBy(() -> resolver.resolve("STUDENT_ENROLLED", ENROLLMENT_ID, payload))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Enrollment courseCohortId must match canonical course_cohort_id");
    }

    @Test
    @DisplayName("An agreeing projection-priority alias retains canonical ownership")
    void resolve_matchingProjectionAlias_returnsCanonicalCohort() throws JsonProcessingException {
        // GIVEN
        ObjectNode payload = (ObjectNode) payload("\"" + ENROLLMENT_ID + "\"", "\"" + COHORT_ID + "\"");
        payload.put("courseCohortId", COHORT_ID);

        // WHEN
        String courseId = resolver.resolve("STUDENT_UNENROLLED", ENROLLMENT_ID, payload);

        // THEN
        assertThat(courseId).isEqualTo(COHORT_ID);
    }

    @ParameterizedTest
    @ValueSource(strings = {"enrollment_id", "course_cohort_id"})
    @DisplayName("Canonical enrollment fields reject edge whitespace before projection can trim it")
    void resolve_paddedCanonicalIdentity_rejectsIdentity(String field) throws JsonProcessingException {
        // GIVEN
        ObjectNode payload = (ObjectNode) payload("\"" + ENROLLMENT_ID + "\"", "\"" + COHORT_ID + "\"");
        payload.put(field, " " + payload.get(field).textValue() + " ");

        // WHEN
        // THEN
        assertThatThrownBy(() -> resolver.resolve("STUDENT_ENROLLED", ENROLLMENT_ID, payload))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Enrollment identity requires textual nonblank enrollment_id and course_cohort_id");
    }

    @ParameterizedTest
    @ValueSource(strings = {"\t", "\n", "\u2003", "\0"})
    @DisplayName("Canonical identities reject ASCII control and Unicode edge padding")
    void resolve_controlOrUnicodePadding_rejectsIdentity(String padding) throws JsonProcessingException {
        // GIVEN
        ObjectNode payload = (ObjectNode) payload("\"" + ENROLLMENT_ID + "\"", "\"" + COHORT_ID + "\"");
        payload.put("course_cohort_id", padding + COHORT_ID + padding);

        // WHEN
        // THEN
        assertThatThrownBy(() -> resolver.resolve("STUDENT_ENROLLED", ENROLLMENT_ID, payload))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Enrollment identity requires textual nonblank enrollment_id and course_cohort_id");
    }

    @Test
    @DisplayName("A padded projection-priority alias is not silently normalized")
    void resolve_paddedProjectionAlias_rejectsIdentity() throws JsonProcessingException {
        // GIVEN
        ObjectNode payload = (ObjectNode) payload("\"" + ENROLLMENT_ID + "\"", "\"" + COHORT_ID + "\"");
        payload.put("courseCohortId", " " + COHORT_ID + " ");

        // WHEN
        // THEN
        assertThatThrownBy(() -> resolver.resolve("STUDENT_ENROLLED", ENROLLMENT_ID, payload))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Enrollment courseCohortId must match canonical course_cohort_id");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ROSTER_UPDATED", "SURVEY_SUBMITTED", "SURVEY_SUMMARY_CLOSED",
            "COURSE_COHORT_ACTIVATED", "COURSE_COHORT_ARCHIVED", "FUTURE_EVENT"})
    @DisplayName("Nonenrollment event paths preserve their existing legacy partition keys")
    void resolve_nonEnrollmentEvent_returnsUnchangedKey(String eventType) {
        // GIVEN
        String legacyKey = "cur-2026-2w2";

        // WHEN
        String courseId = resolver.resolve(eventType, legacyKey, null);

        // THEN
        assertThat(courseId).isEqualTo(legacyKey);
    }

    /** Builds payloads without coercing identity field types.
     * @param enrollmentJson enrollment JSON literal
     * @param cohortJson cohort JSON literal
     * @return parsed event payload
     * @throws JsonProcessingException if a fixture is invalid
     */
    private JsonNode payload(String enrollmentJson, String cohortJson) throws JsonProcessingException {
        return JSON.readTree("{\"enrollment_id\":" + enrollmentJson
                + ",\"course_cohort_id\":" + cohortJson + "}");
    }
}
