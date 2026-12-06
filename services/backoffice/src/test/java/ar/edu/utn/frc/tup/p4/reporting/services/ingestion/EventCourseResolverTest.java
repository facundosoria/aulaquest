package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

import ar.edu.utn.frc.tup.p4.reporting.services.challengeformat.ChallengeField;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests of the course and challenge lookup of the ingestion monitor (HU21, S3-19; #223).
 */
@Tag("unit")
class EventCourseResolverTest {

    private static final String COHORT = "6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b";

    private static final String CHALLENGE = "3b2a1c0d-9e8f-4a7b-8c6d-5e4f3a2b1c0d";

    private final EventCourseResolver resolver = new EventCourseResolver(new ObjectMapper());

    @ParameterizedTest(name = "reads the course from {0}")
    @ValueSource(strings = {"id_course", "course_id", "courseId", "course_cohort_id", "courseCohortId"})
    @DisplayName("courseIdOf reads the course under every name the teams use")
    void courseIdOf_courseUnderAnyKnownName_returnsIt(String field) {
        // GIVEN
        String payload = "{\"" + field + "\": \" " + COHORT + " \", \"student_id\": \"stu-1\"}";

        // WHEN
        String courseId = resolver.courseIdOf(payload);

        // THEN
        assertThat(courseId).isEqualTo(COHORT);
    }

    @ParameterizedTest(name = "reads the course from the parser pointer {0}")
    @MethodSource("challengeCoursePointers")
    @DisplayName("courseIdOf reads every pointer ChallengeField.COURSE declares, so the two lists never drift")
    void courseIdOf_courseUnderAChallengeFieldPointer_returnsIt(String pointer) {
        // GIVEN
        String payload = "{\"" + pointer.substring(1) + "\": \"" + COHORT + "\"}";

        // WHEN
        String courseId = resolver.courseIdOf(payload);

        // THEN
        assertThat(courseId).isEqualTo(COHORT);
    }

    static Stream<String> challengeCoursePointers() {
        return ChallengeField.COURSE.paths(true).stream();
    }

    @Test
    @DisplayName("courseIdOf prefers the contratos-kafka v8 name when an event carries two")
    void courseIdOf_severalNames_prefersTheV8One() {
        // GIVEN
        String payload = "{\"courseId\": \"old\", \"id_course\": \"" + COHORT + "\"}";

        // WHEN
        String courseId = resolver.courseIdOf(payload);

        // THEN
        assertThat(courseId).isEqualTo(COHORT);
    }

    @Test
    @DisplayName("courseIdOf prefers the cohort over a course code, as the course projections do")
    void courseIdOf_cohortAndCourseCode_prefersTheCohort() {
        // GIVEN
        String payload = "{\"course_id\": \"COH-2026-2W2\", \"course_cohort_id\": \"" + COHORT + "\"}";

        // WHEN
        String courseId = resolver.courseIdOf(payload);

        // THEN
        assertThat(courseId).isEqualTo(COHORT);
    }

    @ParameterizedTest(name = "payload {0} is a platform event")
    @ValueSource(strings = {
        "{\"student_id\": \"stu-1\"}",
        "{\"id_course\": null}",
        "{\"id_course\": \"   \"}",
        "{\"id_course\": {\"id\": \"x\"}}",
        "{\"id_course\": true}",
        "[\"id_course\"]",
        "\"id_course\"",
        "{not json",
        "   "
    })
    @DisplayName("courseIdOf answers null, without failing, when there is no usable course")
    void courseIdOf_noUsableCourse_returnsNull(String payload) {
        // GIVEN a stored payload without a usable course (the parameter)
        String stored = payload;

        // WHEN
        String courseId = resolver.courseIdOf(stored);

        // THEN
        assertThat(courseId).isNull();
    }

    @ParameterizedTest(name = "payload \"{0}\" is a platform event")
    @NullAndEmptySource
    @DisplayName("courseIdOf answers null for an event stored without payload")
    void courseIdOf_noPayload_returnsNull(String payload) {
        // GIVEN an event stored with a null or empty payload (the parameter)
        String stored = payload;

        // WHEN
        String courseId = resolver.courseIdOf(stored);

        // THEN
        assertThat(courseId).isNull();
    }

    @Test
    @DisplayName("courseIdOf reads a numeric course id as text")
    void courseIdOf_numericCourse_returnsItsText() {
        // GIVEN
        String payload = "{\"course_id\": 42}";

        // WHEN
        String courseId = resolver.courseIdOf(payload);

        // THEN
        assertThat(courseId).isEqualTo("42");
    }

    @ParameterizedTest(name = "reads the challenge from the parser pointer {0}")
    @MethodSource("challengePointers")
    @DisplayName("challengeIdOf reads every pointer ChallengeField.CHALLENGE declares, so the two lists never drift")
    void challengeIdOf_challengeUnderAChallengeFieldPointer_returnsIt(String pointer) {
        // GIVEN
        String payload = "{\"" + pointer.substring(1) + "\": \" " + CHALLENGE + " \", "
                + "\"course_id\": \"" + COHORT + "\"}";

        // WHEN
        String challengeId = resolver.challengeIdOf(payload);

        // THEN
        assertThat(challengeId).isEqualTo(CHALLENGE);
    }

    static Stream<String> challengePointers() {
        return ChallengeField.CHALLENGE.paths(true).stream();
    }

    @Test
    @DisplayName("challengeIdOf prefers the contratos-kafka v8 name when an event carries two")
    void challengeIdOf_severalNames_prefersTheV8One() {
        // GIVEN
        String payload = "{\"challengeId\": \"old\", \"challenge_id\": \"" + CHALLENGE + "\"}";

        // WHEN
        String challengeId = resolver.challengeIdOf(payload);

        // THEN
        assertThat(challengeId).isEqualTo(CHALLENGE);
    }

    @ParameterizedTest(name = "payload {0} names no challenge")
    @ValueSource(strings = {
        "{\"course_id\": \"c-1\"}",
        "{\"challenge_id\": null}",
        "{\"challenge_id\": \"   \"}",
        "{\"challenge_id\": {\"id\": \"x\"}}",
        "{\"challenge_id\": false}",
        "[\"challenge_id\"]",
        "{not json",
        "   "
    })
    @NullAndEmptySource
    @DisplayName("challengeIdOf answers null, without failing, when there is no usable challenge")
    void challengeIdOf_noUsableChallenge_returnsNull(String payload) {
        // GIVEN a stored payload without a usable challenge (the parameter)
        String stored = payload;

        // WHEN
        String challengeId = resolver.challengeIdOf(stored);

        // THEN
        assertThat(challengeId).isNull();
    }

    @Test
    @DisplayName("challengeIdOf reads a numeric challenge id as text")
    void challengeIdOf_numericChallenge_returnsItsText() {
        // GIVEN
        String payload = "{\"id_challenge\": 7}";

        // WHEN
        String challengeId = resolver.challengeIdOf(payload);

        // THEN
        assertThat(challengeId).isEqualTo("7");
    }
}
