package ar.edu.utn.frc.tup.p4.administration.services;

import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditQueryDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Verifies immutable normalization of audit query filters. */
@Tag("unit")
@DisplayName("Audit history filter")
class AuditHistoryFilterTest {

    /** Verifies normalization, including repeated comma-separated types. */
    @Test
    @DisplayName("All filters normalize without restricting event types")
    void of_rawFilters_normalizesAllFields() {
        // GIVEN
        UUID course = UUID.randomUUID();
        Instant at = Instant.parse("2026-01-01T00:00:00Z");
        // WHEN
        AuditHistoryFilter filter = AuditHistoryFilter.of(AuditQueryDto.builder()
                .resource(" key ").actorId(" actor ")
                .eventType(Arrays.asList(null, "", " NEW,OTHER ", "NEW"))
                .entityType(List.of(" COURSE,PARAMETER ", "COURSE"))
                .courseId(course).q(" text ").from(at).to(at).build());
        // THEN
        assertEquals("key", filter.resource());
        assertEquals("actor", filter.actorId());
        assertEquals(Set.of("NEW", "OTHER"), filter.eventTypes());
        assertEquals(Set.of("COURSE", "PARAMETER"), filter.entityTypes());
        assertEquals(course, filter.courseId());
        assertEquals("text", filter.text());
        assertEquals(at, filter.from());
        assertEquals(at, filter.to());
        assertThrows(UnsupportedOperationException.class, () -> filter.eventTypes().add("X"));
        assertThrows(UnsupportedOperationException.class, () -> filter.entityTypes().add("X"));
    }

    /** Verifies blanks and compatibility with export callers. */
    @Test
    @DisplayName("Blank or missing filters mean no narrowing")
    void of_emptyFilters_returnsNoneEquivalent() {
        // GIVEN / WHEN
        AuditHistoryFilter filter = AuditHistoryFilter.of(AuditQueryDto.builder()
                .resource(" ").actorId("").eventType(List.of(" , ")).q("\t").build());
        // THEN
        assertEquals(AuditHistoryFilter.NONE, filter);
        assertEquals(AuditHistoryFilter.NONE, AuditHistoryFilter.of(null));
        assertEquals(AuditHistoryFilter.NONE, AuditHistoryFilter.of(null, null, null, null, null));
    }
}