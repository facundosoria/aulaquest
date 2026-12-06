package ar.edu.utn.frc.tup.p4.reporting.services.lives;

import ar.edu.utn.frc.tup.p4.reporting.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.reporting.entities.LivesBalanceSource;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentLivesBalance;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Tests of the projection of LIFE_CREDITED / LIFE_DEBITED (T08) into the
 * current lives of the students (V51): the balance is copied as T08 sends it,
 * and an event without strict ids, an integer current_lives or a timestamp
 * within the clock tolerance is unusable, so it goes to the DLT.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("StudentLivesEventProjection")
class StudentLivesEventProjectionTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final UUID EVENT_ID = UUID.fromString("7d0f0d6e-0008-4c1a-9a51-000000000001");
    private static final Instant NOW = Instant.parse("2026-10-18T12:30:00Z");
    private static final Instant TIMESTAMP = Instant.parse("2026-10-18T12:00:00Z");
    private static final OffsetDateTime AS_OF = OffsetDateTime.ofInstant(TIMESTAMP, ZoneOffset.UTC);
    private static final String COURSE = "11111111-1111-4111-8111-111111111111";
    private static final String STUDENT = "22222222-2222-4222-8222-222222222222";

    @Mock
    private StudentLivesBalanceStore store;

    private StudentLivesEventProjection projection;

    @BeforeEach
    void setUp() {
        projection = new StudentLivesEventProjection(store, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static EventEnvelope<JsonNode> envelope(String eventType, String payload, Instant timestamp) {
        try {
            JsonNode node = payload == null ? null : MAPPER.readTree(payload);
            return new EventEnvelope<>(EVENT_ID, eventType, 1, timestamp, "tema-08-accounting-service", node);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String credited(String currentLives) {
        return "{\"student_id\":\"" + STUDENT + "\",\"course_id\":\"" + COURSE + "\",\"lives_awarded\":1,"
                + "\"current_lives\":" + currentLives + ",\"movement_type\":\"CHALLENGE_RECOVERY_CREDIT\","
                + "\"source_reference_id\":\"ch-1\",\"never_lost_a_life\":false}";
    }

    private void assertWritten(int currentLives) {
        ArgumentCaptor<StudentLivesBalance> captor = ArgumentCaptor.forClass(StudentLivesBalance.class);
        verify(store).applyEvent(captor.capture());
        StudentLivesBalance balance = captor.getValue();
        assertEquals(COURSE, balance.getCourseId());
        assertEquals(STUDENT, balance.getStudentId());
        assertEquals(currentLives, balance.getCurrentLives());
        assertEquals(LivesBalanceSource.EVENT, balance.getSource());
        assertEquals(AS_OF, balance.getAsOf());
        assertEquals(EVENT_ID.toString(), balance.getLastEventId());
    }

    @Test
    @DisplayName("It reads LIFE_CREDITED and LIFE_DEBITED and nothing else of accounting.events")
    void handles_eventTypes_onlyTheLivesMovements() {
        // GIVEN / WHEN / THEN
        assertTrue(projection.handles("LIFE_CREDITED"));
        assertTrue(projection.handles("LIFE_DEBITED"));
        assertFalse(projection.handles("BALANCE_CREDITED"));
        assertFalse(projection.handles("LIFE_MOVEMENT_REVERSED"));
    }

    @Test
    @DisplayName("A credit is usable and writes current_lives as the balance after the movement")
    void project_lifeCredited_writesCurrentLives() {
        // GIVEN
        EventEnvelope<JsonNode> event = envelope("LIFE_CREDITED", credited("3"), TIMESTAMP);
        when(store.applyEvent(any())).thenReturn(true);

        // WHEN
        boolean usable = projection.isUsable(event);
        projection.project(event);

        // THEN
        assertTrue(usable);
        assertWritten(3);
    }

    @Test
    @DisplayName("A credit with lives_awarded 0 (account at its maximum) still writes current_lives")
    void project_lifeCreditedWithZeroAwarded_writesCurrentLives() {
        // GIVEN
        when(store.applyEvent(any())).thenReturn(true);
        String payload = credited("3").replace("\"lives_awarded\":1", "\"lives_awarded\":0");

        // WHEN
        projection.project(envelope("LIFE_CREDITED", payload, TIMESTAMP));

        // THEN
        assertWritten(3);
    }

    @Test
    @DisplayName("A debit writes the balance left after losing the life")
    void project_lifeDebited_writesCurrentLives() {
        // GIVEN
        when(store.applyEvent(any())).thenReturn(true);
        String payload = "{\"student_id\":\"" + STUDENT + "\",\"course_id\":\"" + COURSE + "\",\"quantity\":1,"
                + "\"current_lives\":0,\"movement_type\":\"CHALLENGE_DEDUCT\",\"never_lost_a_life\":false}";

        // WHEN
        projection.project(envelope("LIFE_DEBITED", payload, TIMESTAMP));

        // THEN
        assertWritten(0);
    }

    @Test
    @DisplayName("Lives above max_lives of PAR-12 are stored as T08 sends them")
    void project_livesAboveMaxLives_storesThemAsSent() {
        // GIVEN
        when(store.applyEvent(any())).thenReturn(true);

        // WHEN
        projection.project(envelope("LIFE_CREDITED", credited("7"), TIMESTAMP));

        // THEN
        assertWritten(7);
    }

    @Test
    @DisplayName("An event the store finds older than a stored event is ignored without failing")
    void project_outOfOrderEvent_isIgnoredByTheStore() {
        // GIVEN
        EventEnvelope<JsonNode> event = envelope("LIFE_DEBITED", credited("1"), TIMESTAMP);
        when(store.applyEvent(any())).thenReturn(false);

        // WHEN
        projection.project(event);

        // THEN
        assertTrue(projection.isUsable(event));
        verify(store).applyEvent(any());
    }

    @Test
    @DisplayName("The camelCase names of the Skill Hub contract are read too")
    void project_camelCasePayload_writesCurrentLives() {
        // GIVEN
        when(store.applyEvent(any())).thenReturn(true);
        String payload = "{\"studentId\":\"" + STUDENT + "\",\"courseId\":\"" + COURSE + "\",\"currentLives\":2}";

        // WHEN
        projection.project(envelope("LIFE_CREDITED", payload, TIMESTAMP));

        // THEN
        assertWritten(2);
    }

    @Test
    @DisplayName("A timestamp within the clock tolerance is usable")
    void isUsable_timestampSlightlyAhead_isUsable() {
        // GIVEN
        Instant ahead = NOW.plus(Duration.ofMinutes(4));

        // WHEN / THEN
        assertTrue(projection.isUsable(envelope("LIFE_CREDITED", credited("2"), ahead)));
    }

    @Test
    @DisplayName("A timestamp beyond the clock tolerance is unusable: it would block every later movement")
    void isUsable_timestampInTheFuture_isUnusable() {
        // GIVEN
        Instant future = NOW.plus(Duration.ofMinutes(6));

        // WHEN / THEN
        assertFalse(projection.isUsable(envelope("LIFE_CREDITED", credited("2"), future)));
        verifyNoInteractions(store);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "{\"course_id\":\"C-1\",\"current_lives\":2}",
        "{\"student_id\":\"S-1\",\"current_lives\":2}",
        "{\"student_id\":\"S-1\",\"course_id\":\"C-1\"}",
        "{\"student_id\":\"S-1\",\"course_id\":\"C-1\",\"current_lives\":null}",
        "{\"student_id\":\"S-1\",\"course_id\":\"C-1\",\"current_lives\":-1}",
        "{\"student_id\":\"S-1\",\"course_id\":\"C-1\",\"current_lives\":2.5}",
        "{\"student_id\":\"S-1\",\"course_id\":\"C-1\",\"current_lives\":2.0}",
        "{\"student_id\":\"S-1\",\"course_id\":\"C-1\",\"current_lives\":\"2\"}",
        "{\"student_id\":\"S-1\",\"course_id\":\"C-1\",\"current_lives\":3000000000}",
        "{\"student_id\":\"S-1\",\"course_id\":\"ALL\",\"current_lives\":2}",
        "{\"student_id\":\" S-1\",\"course_id\":\"C-1\",\"current_lives\":2}",
        "{\"student_id\":\"S-1\\u200B\",\"course_id\":\"C-1\",\"current_lives\":2}",
        "{\"student_id\":\"S-\\uD83D\\uDE00\",\"course_id\":\"C-1\",\"current_lives\":2}",
        "{\"student_id\":\"..\",\"course_id\":\"C-1\",\"current_lives\":2}",
        "{\"student_id\":\"a.b\",\"course_id\":\"C-1\",\"current_lives\":2}",
        "{\"student_id\":\"S-1\",\"course_id\":\"C/1\",\"current_lives\":2}",
        "{\"student_id\":\"\",\"course_id\":\"C-1\",\"current_lives\":2}",
        "{\"student_id\":42,\"course_id\":\"C-1\",\"current_lives\":2}",
        "{\"student_id\":\"S-1\",\"course_id\":\"C-1-0123456789-0123456789-0123456789-0123456789-0123456789-0123456789\","
                + "\"current_lives\":2}",
        "[1, 2]",
        "\"text\""
    })
    @DisplayName("A payload without strict ids or an integer current_lives is unusable")
    void isUsable_unusablePayload_returnsFalse(String payload) {
        // GIVEN / WHEN
        boolean usable = projection.isUsable(envelope("LIFE_CREDITED", payload, TIMESTAMP));

        // THEN
        assertFalse(usable);
        verifyNoInteractions(store);
    }

    @Test
    @DisplayName("An event without payload is unusable")
    void isUsable_missingPayload_returnsFalse() {
        // GIVEN / WHEN / THEN
        assertFalse(projection.isUsable(envelope("LIFE_CREDITED", null, TIMESTAMP)));
    }

    @Test
    @DisplayName("An event without timestamp cannot be ordered and is unusable")
    void isUsable_missingTimestamp_returnsFalse() {
        // GIVEN / WHEN / THEN
        assertFalse(projection.isUsable(envelope("LIFE_CREDITED", credited("2"), null)));
    }

    @Test
    @DisplayName("Projecting an unusable event writes nothing")
    void project_unusableEvent_writesNothing() {
        // GIVEN / WHEN
        projection.project(envelope("LIFE_CREDITED", credited("\"2\""), TIMESTAMP));

        // THEN
        verifyNoInteractions(store);
    }
}
