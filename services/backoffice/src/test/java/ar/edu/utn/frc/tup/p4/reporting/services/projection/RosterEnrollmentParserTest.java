package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import ar.edu.utn.frc.tup.p4.reporting.entities.IngestedEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RosterEnrollmentParserTest {

    private static final OffsetDateTime OCCURRED_AT = OffsetDateTime.of(2026, 10, 1, 12, 0, 0, 0, ZoneOffset.UTC);

    private RosterEnrollmentParser parser;

    @BeforeEach
    void setUp() {
        parser = new RosterEnrollmentParser(new ObjectMapper());
    }

    private static IngestedEvent event(String payload) {
        return event(RosterEnrollmentParser.ROSTER_UPDATED, payload);
    }

    private static IngestedEvent event(String eventType, String payload) {
        IngestedEvent event = new IngestedEvent();
        event.setEventId("evt-r");
        event.setEventType(eventType);
        event.setOccurredAt(OCCURRED_AT);
        event.setPayload(payload);
        return event;
    }

    @Test
    @DisplayName("An enrollment in camelCase is read with its enrolledAt")
    void parse_camelCaseEnrollment_returnsIt() {
        // WHEN
        Optional<RosterEnrollment> enrollment = parser.parse(event(
                "{\"courseId\":\"c-1\",\"studentId\":\"u-1\",\"change\":\"ENROLLED\","
                        + "\"enrolledAt\":\"2026-09-15T10:00:00Z\"}"));

        // THEN
        assertEquals(Optional.of(new RosterEnrollment("c-1", "u-1",
                OffsetDateTime.of(2026, 9, 15, 10, 0, 0, 0, ZoneOffset.UTC), RosterAction.ENROLL)), enrollment);
    }

    @Test
    @DisplayName("Official STUDENT_ENROLLED event with courseCohortId is parsed successfully")
    void parse_officialStudentEnrolled_returnsEnrollAction() {
        // GIVEN
        IngestedEvent event = event(RosterEnrollmentParser.STUDENT_ENROLLED,
                "{\"enrollmentId\":\"e-1\",\"courseCohortId\":\"cohort-uuid\",\"studentId\":\"student-uuid\","
                        + "\"validationType\":\"ROSTER_MATCH\",\"enrolledAt\":\"2026-10-08T11:30:00Z\"}");

        // WHEN
        Optional<RosterEnrollment> enrollment = parser.parse(event);

        // THEN
        assertEquals(Optional.of(new RosterEnrollment("cohort-uuid", "student-uuid",
                OffsetDateTime.of(2026, 10, 8, 11, 30, 0, 0, ZoneOffset.UTC), RosterAction.ENROLL)), enrollment);
    }

    @Test
    @DisplayName("Official STUDENT_UNENROLLED event with courseCohortId is parsed as unenrollment")
    void parse_officialStudentUnenrolled_returnsUnenrollAction() {
        // GIVEN
        IngestedEvent event = event(RosterEnrollmentParser.STUDENT_UNENROLLED,
                "{\"enrollmentId\":\"e-1\",\"courseCohortId\":\"cohort-uuid\",\"studentId\":\"student-uuid\","
                        + "\"reason\":\"WITHDRAWAL\",\"unenrolledAt\":\"2026-10-09T14:45:00Z\"}");

        // WHEN
        Optional<RosterEnrollment> enrollment = parser.parse(event);

        // THEN
        assertEquals(Optional.of(new RosterEnrollment("cohort-uuid", "student-uuid",
                OffsetDateTime.of(2026, 10, 9, 14, 45, 0, 0, ZoneOffset.UTC), RosterAction.UNENROLL)), enrollment);
    }

    @Test
    @DisplayName("Snake case ids are accepted and a missing enrolledAt uses the envelope instant")
    void parse_snakeCaseWithoutEnrolledAt_usesOccurredAt() {
        // WHEN
        Optional<RosterEnrollment> enrollment = parser.parse(event("{\"id_course\":\"c-1\",\"id_user\":\"u-1\"}"));

        // THEN
        assertEquals(Optional.of(new RosterEnrollment("c-1", "u-1", OCCURRED_AT, RosterAction.ENROLL)), enrollment);
    }

    @Test
    @DisplayName("Canonical snake_case identifiers: course_id and student_id are accepted")
    void parse_canonicalSnakeCaseIdentifiers_parsedCorrectly() {
        // GIVEN
        IngestedEvent event = event(RosterEnrollmentParser.STUDENT_ENROLLED,
                "{\"course_id\":\"c-canonical\",\"student_id\":\"s-canonical\",\"enrolled_at\":\"2026-10-06T10:00:00Z\"}");

        // WHEN
        Optional<RosterEnrollment> enrollment = parser.parse(event);

        // THEN
        assertEquals(Optional.of(new RosterEnrollment("c-canonical", "s-canonical",
                OffsetDateTime.of(2026, 10, 6, 10, 0, 0, 0, ZoneOffset.UTC), RosterAction.ENROLL)), enrollment);
    }

    @Test
    @DisplayName("Canonical snake_case aliases: course_cohort_id and user_id are accepted")
    void parse_canonicalSnakeCaseAliases_parsedCorrectly() {
        // GIVEN
        IngestedEvent event = event(RosterEnrollmentParser.STUDENT_UNENROLLED,
                "{\"course_cohort_id\":\"cohort-99\",\"user_id\":\"usr-88\",\"unenrolled_at\":\"2026-10-07T12:00:00Z\"}");

        // WHEN
        Optional<RosterEnrollment> enrollment = parser.parse(event);

        // THEN
        assertEquals(Optional.of(new RosterEnrollment("cohort-99", "usr-88",
                OffsetDateTime.of(2026, 10, 7, 12, 0, 0, 0, ZoneOffset.UTC), RosterAction.UNENROLL)), enrollment);
    }

    @Test
    @DisplayName("Tolerant attribute names: userId and courseCohortId with snake_case enrolled_at are accepted")
    void parse_tolerantAttributeNames_parsedCorrectly() {
        // GIVEN
        IngestedEvent event = event(RosterEnrollmentParser.STUDENT_ENROLLED,
                "{\"courseCohortId\":\"c-10\",\"userId\":\"u-20\",\"enrolled_at\":\"2026-10-05T09:00:00Z\"}");

        // WHEN
        Optional<RosterEnrollment> enrollment = parser.parse(event);

        // THEN
        assertEquals(Optional.of(new RosterEnrollment("c-10", "u-20",
                OffsetDateTime.of(2026, 10, 5, 9, 0, 0, 0, ZoneOffset.UTC), RosterAction.ENROLL)), enrollment);
    }

    @Test
    @DisplayName("Unenrollments in ROSTER_UPDATED with action removed return UNENROLL action")
    void parse_unenrollment_returnsUnenrollAction() {
        // WHEN
        Optional<RosterEnrollment> enrollment = parser.parse(event(
                "{\"courseId\":\"c-1\",\"studentId\":\"u-1\",\"action\":\"removed\"}"));

        // THEN
        assertEquals(Optional.of(new RosterEnrollment("c-1", "u-1", OCCURRED_AT, RosterAction.UNENROLL)), enrollment);
    }

    @Test
    @DisplayName("A DROPPED change is treated as an unenrollment")
    void parse_droppedChange_returnsUnenrollAction() {
        // WHEN
        Optional<RosterEnrollment> enrollment = parser.parse(event(
                "{\"courseId\":\"c-1\",\"studentId\":\"u-1\",\"change\":\"DROPPED\"}"));

        // THEN
        assertEquals(Optional.of(new RosterEnrollment("c-1", "u-1", OCCURRED_AT, RosterAction.UNENROLL)), enrollment);
    }

    @Test
    @DisplayName("A missing course with a present student is skipped")
    void parse_missingCourse_returnsEmpty() {
        // WHEN
        Optional<RosterEnrollment> enrollment = parser.parse(event("{\"studentId\":\"u-1\"}"));

        // THEN
        assertTrue(enrollment.isEmpty());
    }

    @Test
    @DisplayName("Missing ids or unreadable payloads are skipped without failing")
    void parse_badPayloads_returnEmpty() {
        assertTrue(parser.parse(event("{\"courseId\":\"c-1\"}")).isEmpty());
        assertTrue(parser.parse(event("{ not json")).isEmpty());
        assertTrue(parser.parse(event(null)).isEmpty());
        assertTrue(parser.parse(event("[1,2]")).isEmpty());
        assertTrue(parser.parse(null).isEmpty());
    }

    @Test
    @DisplayName("An unknown event type returns empty")
    void parse_unknownEventType_returnsEmpty() {
        IngestedEvent event = event("UNKNOWN_EVENT", "{\"courseCohortId\":\"c-1\",\"studentId\":\"u-1\"}");
        assertTrue(parser.parse(event).isEmpty());
    }

    @Test
    @DisplayName("An enrolled_at snake_case timestamp is read instead of the envelope")
    void parse_snakeCaseEnrolledAt_readsIt() {
        // WHEN
        Optional<RosterEnrollment> enrollment = parser.parse(event(
                "{\"id_course\":\"c-1\",\"id_user\":\"u-1\",\"enrolled_at\":\"2026-09-20T08:00:00Z\"}"));

        // THEN
        assertEquals(Optional.of(new RosterEnrollment("c-1", "u-1",
                OffsetDateTime.of(2026, 9, 20, 8, 0, 0, 0, ZoneOffset.UTC), RosterAction.ENROLL)), enrollment);
    }

    @Test
    @DisplayName("A blank change field is ignored and the enrollment is projected as ENROLL")
    void parse_blankChange_isIgnored() {
        // WHEN
        Optional<RosterEnrollment> enrollment = parser.parse(event(
                "{\"courseId\":\"c-1\",\"studentId\":\"u-1\",\"change\":\"   \"}"));

        // THEN
        assertEquals(Optional.of(new RosterEnrollment("c-1", "u-1", OCCURRED_AT, RosterAction.ENROLL)), enrollment);
    }
}
