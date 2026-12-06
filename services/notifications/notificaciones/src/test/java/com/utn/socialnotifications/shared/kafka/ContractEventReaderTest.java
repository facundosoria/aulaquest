package com.utn.socialnotifications.shared.kafka;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ContractEventReaderTest {

    private final ContractEventReader reader = new ContractEventReader(new ObjectMapper().findAndRegisterModules());

    @Test
    void reads_snake_case_contract_fields_and_ignores_extra_data() throws Exception {
        UUID eventId = UUID.randomUUID();

        ContractEnvelope envelope = reader.read("""
                {"event_id":"%s","event_type":"SOMETHING","event_version":1,
                "timestamp":"2026-10-03T14:10:00Z","producer":"tema-x","module":"ignored",
                "payload":{"student_id":"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa","extra":"ignored"}}
                """.formatted(eventId));

        assertEquals(eventId, envelope.eventId());
        assertEquals("SOMETHING", envelope.eventType());
        assertEquals(1, envelope.eventVersion());
        assertEquals(Instant.parse("2026-10-03T14:10:00Z"), envelope.timestamp());
        assertEquals("tema-x", envelope.producer());
        assertEquals(UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"),
                envelope.payload().uuid(new FieldAliases("student_id", "studentId")));
        assertNull(envelope.payload().text(new FieldAliases("module")));
    }

    @Test
    void reads_configured_aliases_and_prefers_canonical_name() throws Exception {
        UUID canonical = UUID.randomUUID();
        UUID alias = UUID.randomUUID();

        ContractEnvelope envelope = reader.read("""
                {"event_id":"%s","UUID":"%s","eventType":"SOMETHING","version":"1",
                "payload":{"student_id":"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
                "studentId":"bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"}}
                """.formatted(canonical, alias));

        assertEquals(canonical, envelope.eventId());
        assertEquals("SOMETHING", envelope.eventType());
        assertEquals(1, envelope.eventVersion());
        assertEquals(UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"),
                envelope.payload().uuid(new FieldAliases("student_id", "studentId")));
    }

    @Test
    void reads_optional_organization_id() throws Exception {
        UUID organizationId = UUID.randomUUID();
        ContractEnvelope envelope = reader.read("""
                {"event_type":"SOMETHING","organization_id":"%s","payload":{}}
                """.formatted(organizationId));

        assertEquals(organizationId, envelope.organizationId());
    }

    @Test
    void supports_uuid_sets_and_malformed_values_are_dropped() throws Exception {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();

        ContractEnvelope envelope = reader.read("""
                {"event_id":"%s","event_type":"SOMETHING","event_version":1,
                "payload":{"studentUserIds":["%s","not-a-uuid","%s"]}}
                """.formatted(UUID.randomUUID(), first, second));

        assertEquals(Set.of(first, second), envelope.payload().uuidSet(
                new FieldAliases("student_user_ids", "studentUserIds")));
    }

    @Test
    void envelopeWithOrganizationIdIsAccepted() throws Exception {
        UUID eventId = UUID.randomUUID();

        ContractEnvelope envelope = reader.read("""
                {"event_id":"%s","event_type":"SOMETHING","event_version":1,
                "timestamp":"2026-10-03T14:10:00Z","producer":"tema-x",
                "payload":{"student_id":"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"},
                "organization_id":"0a000000-0000-4000-8000-00000000000a"}
                """.formatted(eventId));

        assertEquals(eventId, envelope.eventId());
        assertEquals("SOMETHING", envelope.eventType());
        assertEquals(1, envelope.eventVersion());
        assertEquals(UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"),
                envelope.payload().uuid(new FieldAliases("student_id")));
    }

    @Test
    void envelopeWithoutOrganizationIdIsAccepted() throws Exception {
        UUID eventId = UUID.randomUUID();

        ContractEnvelope envelope = reader.read("""
                {"event_id":"%s","event_type":"SOMETHING","event_version":1,
                "timestamp":"2026-10-03T14:10:00Z","producer":"tema-x",
                "payload":{"student_id":"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"}}
                """.formatted(eventId));

        assertEquals(eventId, envelope.eventId());
        assertEquals("SOMETHING", envelope.eventType());
    }

    @Test
    void malformed_json_is_not_normalized() {
        assertThrows(JsonProcessingException.class, () -> reader.read("{ bad-json"));
    }

    @Test
    void canonical_field_names_must_be_snake_case() {
        assertThrows(IllegalArgumentException.class, () -> new FieldAliases("studentId", "student_id"));
    }

    @Test
    void always_returns_payload_wrapper() throws Exception {
        ContractEnvelope envelope = reader.read("{\"event_type\":\"SOMETHING\"}");

        assertNotNull(envelope.payload());
        assertNull(envelope.payload().text(new FieldAliases("anything")));
    }
}
