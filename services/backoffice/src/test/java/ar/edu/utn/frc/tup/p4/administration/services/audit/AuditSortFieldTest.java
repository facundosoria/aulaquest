package ar.edu.utn.frc.tup.p4.administration.services.audit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Verifies the public wire sort parser. */
@Tag("unit")
@DisplayName("Audit sort fields")
class AuditSortFieldTest {

    /** Checks every supported field and its attribute. */
    @ParameterizedTest
    @CsvSource({"occurred_at,occurredAt", "entity_key,entityKey",
            "entity_name,entityLabel", "actor_name,actorName",
            "event_type,eventType", "entity_type,entityType"})
    @DisplayName("Every wire field resolves to its stored attribute")
    void field_supportedWire_resolvesAttribute(String wire, String attribute) {
        // GIVEN
        String sort = wire.toUpperCase(Locale.ROOT) + ",DESC";
        // WHEN
        AuditSortField field = AuditSortField.field(sort);
        // THEN
        assertEquals(attribute, field.getAttribute());
        assertTrue(AuditSortField.isDescending(sort));
        assertFalse(AuditSortField.isDescending(wire));
    }

    /** Checks omitted sort defaults. */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t"})
    @DisplayName("An omitted sort means newest first")
    void field_omitted_defaultsToOccurredAtDescending(String sort) {
        // GIVEN / WHEN / THEN
        assertEquals(AuditSortField.OCCURRED_AT, AuditSortField.field(sort));
        assertTrue(AuditSortField.isDescending(sort));
    }

    /** Checks invalid sort rejection. */
    @ParameterizedTest
    @ValueSource(strings = {"unknown", "entity_key,invalid", "entity_key,asc,desc"})
    @DisplayName("Unknown fields and malformed directions are rejected")
    void field_invalid_throwsBadRequest(String sort) {
        // GIVEN / WHEN / THEN
        assertEquals("Invalid audit sort: " + sort,
                assertThrows(IllegalArgumentException.class, () -> AuditSortField.field(sort)).getMessage());
        assertEquals("Invalid audit sort: " + sort,
                assertThrows(IllegalArgumentException.class, () -> AuditSortField.isDescending(sort)).getMessage());
    }
}