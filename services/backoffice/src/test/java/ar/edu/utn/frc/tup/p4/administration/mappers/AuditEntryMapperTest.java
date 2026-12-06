package ar.edu.utn.frc.tup.p4.administration.mappers;

import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditEntryDto;
import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks every field of the stored audit response. */
@Tag("unit")
@DisplayName("Audit entry mapper")
class AuditEntryMapperTest {

    /** Mapper has no collaborators. */
    private final AuditEntryMapper mapper = new AuditEntryMapper();

    /** Checks the complete response without reconstructing snapshots. */
    @Test
    @DisplayName("Every stored field maps directly and payload has no version")
    void toDto_completeRow_mapsEveryField() {
        // GIVEN
        AuditEntry row = new AuditEntry();
        row.setId(UUID.randomUUID());
        row.setOccurredAt(Instant.parse("2026-10-01T12:00:00Z"));
        row.setEventType("CUSTOM_EVENT");
        row.setEntityType("COURSE");
        row.setEntityKey("key");
        row.setEntityLabel("Historical name");
        row.setActorId("actor");
        row.setActorKind(AuditActorKind.PERSON.name());
        row.setActorName("Actor name");
        row.setActorRole("ADMIN");
        row.setCorrelationId("trace");
        row.setSource("courses");
        row.setCourseId(UUID.randomUUID());
        row.setReason("reason");
        row.setOldValue(Map.of("before", true));
        row.setNewValue(Map.of("after", true));
        // WHEN
        AuditEntryDto dto = mapper.toDto(row);
        // THEN
        assertEquals(row.getId().toString(), dto.getEventId());
        assertEquals(row.getOccurredAt().toString(), dto.getOccurredAt());
        assertEquals(row.getEventType(), dto.getEventType());
        assertEquals(row.getEntityType(), dto.getEntityType());
        assertEquals(row.getEntityKey(), dto.getEntityKey());
        assertEquals(row.getEntityLabel(), dto.getSummaryLabel());
        assertEquals(row.getActorId(), dto.getActorId());
        assertEquals(row.getActorKind(), dto.getActorKind());
        assertEquals(row.getActorName(), dto.getActorName());
        assertEquals(row.getActorRole(), dto.getRole());
        assertEquals(row.getCorrelationId(), dto.getCorrelationId());
        assertEquals(row.getSource(), dto.getSource());
        assertEquals(row.getCourseId(), dto.getCourseId());
        assertEquals(row.getReason(), dto.getReason());
        assertSame(row.getOldValue(), dto.getOldValue());
        assertSame(row.getNewValue(), dto.getNewValue());
        assertEquals(Map.of("resource", "key", "reason", "reason",
                "value", row.getNewValue()), dto.getPayload());
    }

    /** Checks optional data and null input. */
    @Test
    @DisplayName("Null snapshots remain null, including the payload value")
    void toDto_nullOptionalValues_preservesNulls() {
        // GIVEN
        AuditEntry row = new AuditEntry();
        // WHEN
        AuditEntryDto dto = mapper.toDto(row);
        // THEN
        assertNull(dto.getEventId());
        assertNull(dto.getOccurredAt());
        assertNull(dto.getReason());
        assertNull(dto.getActorName());
        assertNull(dto.getActorKind());
        assertNull(dto.getCourseId());
        assertNull(dto.getOldValue());
        assertNull(dto.getNewValue());
        assertEquals(3, dto.getPayload().size());
        assertTrue(dto.getPayload().containsKey("value"));
        assertNull(dto.getPayload().get("value"));
    }
    /** Checks every stored actor discriminator.
     * @param kind stored actor kind
     */
    @ParameterizedTest
    @EnumSource(AuditActorKind.class)
    @DisplayName("Every actor kind maps to its enum name")
    void toDto_eachActorKind_mapsEnumName(AuditActorKind kind) {
        // GIVEN
        AuditEntry row = new AuditEntry();
        row.setActorKind(kind.name());
        // WHEN
        AuditEntryDto dto = mapper.toDto(row);
        // THEN
        assertEquals(kind.name(), dto.getActorKind());
    }

    /** Keeps the mapper's null input contract explicit. */
    @Test
    @DisplayName("A null row maps to null")
    void toDto_nullRow_returnsNull() {
        // GIVEN
        AuditEntry row = null;
        // WHEN
        AuditEntryDto dto = mapper.toDto(row);
        // THEN
        assertNull(dto);
    }
}
