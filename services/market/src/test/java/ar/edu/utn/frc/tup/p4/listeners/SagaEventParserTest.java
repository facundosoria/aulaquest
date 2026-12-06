package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.configs.MappersConfig;
import ar.edu.utn.frc.tup.p4.dtos.events.CourseCohortArchivedDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Unit test for {@link SagaEventParser} (US-138 T07, saga-messaging spec:
 * "Envelope shape"). A valid 6-field envelope parses; malformed JSON or a
 * missing required field throws {@link MalformedEventException}.
 */
class SagaEventParserTest {

    private SagaEventParser sagaEventParser;

    @BeforeEach
    void setUp() {
        sagaEventParser = new SagaEventParser(new ObjectMapper().findAndRegisterModules());
    }

    @Test
    @DisplayName("parse: a valid 6-field envelope parses into the expected EventEnvelope")
    void parse_shouldReturnEnvelope_whenJsonIsValid() {
        String json = """
                {
                  "event_id": "11111111-1111-1111-1111-111111111111",
                  "event_type": "HOLD_CREATED",
                  "event_version": 1,
                  "timestamp": "2026-01-01T00:00:00Z",
                  "producer": "accounting-service",
                  "payload": {"hold_id": "hld-1"}
                }
                """;

        @SuppressWarnings("unchecked")
        EventEnvelope<Map<String, Object>> envelope =
                (EventEnvelope<Map<String, Object>>) (EventEnvelope<?>) sagaEventParser.parse(json, Map.class);

        assertThat(envelope.eventType()).isEqualTo("HOLD_CREATED");
        assertThat(envelope.producer()).isEqualTo("accounting-service");
        assertThat(envelope.payload()).containsEntry("hold_id", "hld-1");
    }

    @Test
    @DisplayName("parse: an optional envelope organization_id parses when present")
    void parse_shouldReadOrganizationId_andToleratePresenceOrAbsence() {
        String template = """
                {
                  "event_id": "11111111-1111-1111-1111-111111111111",
                  "event_type": "HOLD_CREATED",
                  "event_version": 1,
                  "timestamp": "2026-01-01T00:00:00Z",
                  "producer": "accounting-service",
                  %s
                  "payload": {"hold_id": "hld-1"}
                }
                """;

        EventEnvelope<?> carrying = sagaEventParser.parse(
                template.formatted("\"organization_id\": \"0a0a0a0a-0a0a-4a0a-8a0a-0a0a0a0a0a0a\","), Map.class);
        EventEnvelope<?> withoutOrganization = sagaEventParser.parse(template.formatted(""), Map.class);

        assertThat(carrying.organizationId()).hasToString("0a0a0a0a-0a0a-4a0a-8a0a-0a0a0a0a0a0a");
        assertThat(withoutOrganization.organizationId()).isNull();
    }

    @Test
    @DisplayName("parse: a Kafka organization_id header scopes a six-field envelope")
    void parse_shouldApplyOrganizationHeader() {
        String json = """
                {
                  "event_id": "11111111-1111-1111-1111-111111111111",
                  "event_type": "HOLD_CREATED",
                  "event_version": 1,
                  "timestamp": "2026-01-01T00:00:00Z",
                  "producer": "accounting-service",
                  "payload": {"hold_id": "hld-1"}
                }
                """;

        EventEnvelope<?> envelope = sagaEventParser.parse(json, Map.class,
                "0a0a0a0a-0a0a-4a0a-8a0a-0a0a0a0a0a0a".getBytes(StandardCharsets.UTF_8));

        assertThat(envelope.organizationId()).hasToString("0a0a0a0a-0a0a-4a0a-8a0a-0a0a0a0a0a0a");
    }

    @Test
    @DisplayName("parse: conflicting Kafka and envelope organizations are malformed")
    void parse_shouldRejectConflictingOrganizationHeader() {
        String json = """
                {
                  "event_id": "11111111-1111-1111-1111-111111111111",
                  "event_type": "HOLD_CREATED",
                  "event_version": 1,
                  "timestamp": "2026-01-01T00:00:00Z",
                  "producer": "accounting-service",
                  "organization_id": "0a0a0a0a-0a0a-4a0a-8a0a-0a0a0a0a0a0a",
                  "payload": {"hold_id": "hld-1"}
                }
                """;

        assertThrows(MalformedEventException.class, () -> sagaEventParser.parse(json, Map.class,
                "1b1b1b1b-1b1b-4b1b-8b1b-1b1b1b1b1b1b".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("parse: the COURSE_COHORT_ARCHIVED Courses really sends, with actor_id, parses")
    void parse_shouldIgnoreTheActorIdCoursesSends() {
        // Shape written by tpi-course CohortArchivedDispatcher: snake_case envelope of six fields, producer
        // tema-02-cursos-matricula, payload course_cohort_id, course_base_id, actor_id, archived_at.
        String json = """
                {
                  "event_id": "11111111-1111-1111-1111-111111111111",
                  "event_type": "COURSE_COHORT_ARCHIVED",
                  "event_version": 1,
                  "timestamp": "2026-10-17T12:00:00Z",
                  "producer": "tema-02-cursos-matricula",
                  "payload": {
                    "course_cohort_id": "22222222-2222-2222-2222-222222222222",
                    "course_base_id": "33333333-3333-3333-3333-333333333333",
                    "actor_id": "44444444-4444-4444-4444-444444444444",
                    "archived_at": "2026-10-17T12:00:00Z"
                  }
                }
                """;

        EventEnvelope<CourseCohortArchivedDto> envelope = sagaEventParser.parse(json, CourseCohortArchivedDto.class);

        assertThat(envelope.payload().courseCohortId()).hasToString("22222222-2222-2222-2222-222222222222");
        assertThat(envelope.payload().archivedAt()).hasToString("2026-10-17T12:00:00Z");
        assertThat(envelope.organizationId()).isNull();
    }

    @Test
    @DisplayName("parse: an organization_id that is not a UUID is malformed, never read as legacy")
    void parse_shouldRejectAnOrganizationIdThatIsNotAUuid() {
        String json = """
                {
                  "event_id": "11111111-1111-1111-1111-111111111111",
                  "event_type": "HOLD_CREATED",
                  "event_version": 1,
                  "timestamp": "2026-01-01T00:00:00Z",
                  "producer": "accounting-service",
                  "organization_id": "tup",
                  "payload": {}
                }
                """;

        assertThrows(MalformedEventException.class, () -> sagaEventParser.parse(json, Map.class));
    }

    @Test
    @DisplayName("parse: envelope with organization_id and unknown properties parses without MalformedEventException")
    void parse_shouldTolerateUnknownProperties_suchAsOrganizationId() {
        String json = """
                {
                  "event_id": "11111111-1111-1111-1111-111111111111",
                  "event_type": "HOLD_CREATED",
                  "event_version": 1,
                  "timestamp": "2026-01-01T00:00:00Z",
                  "producer": "accounting-service",
                  "organization_id": "0a0a0a0a-0a0a-4a0a-8a0a-0a0a0a0a0a0a",
                  "unknown_additive_field": "ignore_me",
                  "payload": {"hold_id": "hld-1"}
                }
                """;

        @SuppressWarnings("unchecked")
        EventEnvelope<Map<String, Object>> envelope =
                (EventEnvelope<Map<String, Object>>) (EventEnvelope<?>) sagaEventParser.parse(json, Map.class);

        assertThat(envelope.eventType()).isEqualTo("HOLD_CREATED");
        assertThat(envelope.producer()).isEqualTo("accounting-service");
        assertThat(envelope.payload()).containsEntry("hold_id", "hld-1");
    }

    @Test
    @DisplayName("parse: using MappersConfig objectMapper also tolerates unknown properties in envelope and payload")
    void parse_withMappersConfigObjectMapper_toleratesUnknownProperties() {
        SagaEventParser parser = new SagaEventParser(new MappersConfig().objectMapper());
        String json = """
                {
                  "event_id": "11111111-1111-1111-1111-111111111111",
                  "event_type": "HOLD_CREATED",
                  "event_version": 1,
                  "timestamp": "2026-01-01T00:00:00Z",
                  "producer": "accounting-service",
                  "organization_id": "0a0a0a0a-0a0a-4a0a-8a0a-0a0a0a0a0a0a",
                  "payload": {"hold_id": "hld-1", "unknown_payload_property": "ignored"}
                }
                """;

        @SuppressWarnings("unchecked")
        EventEnvelope<Map<String, Object>> envelope =
                (EventEnvelope<Map<String, Object>>) (EventEnvelope<?>) parser.parse(json, Map.class);

        assertThat(envelope.eventType()).isEqualTo("HOLD_CREATED");
        assertThat(envelope.producer()).isEqualTo("accounting-service");
        assertThat(envelope.payload()).containsEntry("hold_id", "hld-1");
    }

    @Test
    @DisplayName("parse: malformed JSON throws MalformedEventException")
    void parse_shouldThrowMalformedEventException_whenJsonIsMalformed() {
        String malformed = "{not-json";

        assertThrows(MalformedEventException.class, () -> sagaEventParser.parse(malformed, Map.class));
    }

    @Test
    @DisplayName("parse: a missing required envelope field throws MalformedEventException")
    void parse_shouldThrowMalformedEventException_whenRequiredFieldMissing() {
        String missingEventType = """
                {
                  "event_id": "11111111-1111-1111-1111-111111111111",
                  "event_version": 1,
                  "timestamp": "2026-01-01T00:00:00Z",
                  "producer": "accounting-service",
                  "payload": {"hold_id": "hld-1"}
                }
                """;

        assertThrows(MalformedEventException.class, () -> sagaEventParser.parse(missingEventType, Map.class));
    }

    @Test
    @DisplayName("eventTypeOf reads only the envelope's event_type (US-6268 T04)")
    void eventTypeOf_readsEventType() {
        SagaEventParser parser = new SagaEventParser(new ObjectMapper());

        assertThat(parser.eventTypeOf(
                "{\"event_type\":\"LIFE_PURCHASE_REJECTED\",\"payload\":{\"anything\":1}}"))
                .isEqualTo("LIFE_PURCHASE_REJECTED");
    }

    @Test
    @DisplayName("eventTypeOf rejects invalid JSON, a missing event_type or a non-textual one")
    void eventTypeOf_rejectsMalformed() {
        SagaEventParser parser = new SagaEventParser(new ObjectMapper());

        for (String json : new String[] {"nope", "{}", "{\"event_type\":1}", "{\"event_type\":\" \"}"}) {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> parser.eventTypeOf(json))
                    .isInstanceOf(MalformedEventException.class);
        }
    }

    @Test
    @DisplayName("producerOf reads only the envelope's producer (US-5193 T03)")
    void producerOf_readsProducer() {
        SagaEventParser parser = new SagaEventParser(new ObjectMapper());

        assertThat(parser.producerOf(
                "{\"producer\":\"market-service\",\"event_type\":\"HOLD_CREATE_REQUESTED\"}"))
                .isEqualTo("market-service");
    }

    @Test
    @DisplayName("producerOf rejects invalid JSON, a missing producer or a non-textual one")
    void producerOf_rejectsMalformed() {
        SagaEventParser parser = new SagaEventParser(new ObjectMapper());

        for (String json : new String[] {"nope", "{}", "{\"producer\":1}", "{\"producer\":\" \"}"}) {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> parser.producerOf(json))
                    .isInstanceOf(MalformedEventException.class);
        }
    }
}
