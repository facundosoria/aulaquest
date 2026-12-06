package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestedEvent;
import ar.edu.utn.frc.tup.p4.reporting.entities.ProjectionCheckpoint;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.PageRequest;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the keyset query the read model projector reads with (#305).
 */
@DataJpaTest
@Tag("unit")
class IngestedEventProjectionQueryTest {

    private static final OffsetDateTime BASE = OffsetDateTime.of(2026, 10, 1, 12, 0, 0, 0, ZoneOffset.UTC);
    private static final OffsetDateTime START = OffsetDateTime.of(1970, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
    private static final UUID NIL = new UUID(0L, 0L);
    private static final List<String> TYPES = List.of("CHALLENGE_COMPLETED", "CHALLENGE_ABORTED");
    private static final String T03 = "T03";

    @Autowired
    private IngestedEventRepository repository;

    private IngestedEvent save(String eventId, String eventType, OffsetDateTime receivedAt) {
        return save(eventId, T03, eventType, receivedAt);
    }

    private IngestedEvent save(String eventId, String sourceTeam, String eventType, OffsetDateTime receivedAt) {
        IngestedEvent event = new IngestedEvent();
        event.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        event.setEventId(eventId);
        event.setSourceTeam(sourceTeam);
        event.setTopic("challenges.events");
        event.setEventType(eventType);
        event.setProducer("challenges-service");
        event.setOccurredAt(receivedAt);
        event.setReceivedAt(receivedAt);
        event.setPayload("{}");
        return repository.saveAndFlush(event);
    }

    private static List<String> ids(List<IngestedEvent> events) {
        return events.stream().map(IngestedEvent::getEventId).toList();
    }

    private static ProjectionCheckpoint after(OffsetDateTime receivedAt, UUID rowId) {
        return new ProjectionCheckpoint("cohort-read-model", receivedAt, rowId, null);
    }

    @Test
    @DisplayName("Only the projected types come back, oldest first")
    void findProjectableAfter_mixedTypes_returnsProjectedTypesOldestFirst() {
        // GIVEN
        save("e-2", "CHALLENGE_ABORTED", BASE.plusMinutes(2));
        save("e-x", "CHALLENGE_OPENED", BASE.plusMinutes(1));
        save("e-1", "CHALLENGE_COMPLETED", BASE.plusMinutes(1));

        // WHEN
        List<IngestedEvent> events = repository.findProjectableAfter(T03, TYPES, after(START, NIL), BASE.plusHours(1),
                PageRequest.of(0, 10));

        // THEN
        assertEquals(List.of("e-1", "e-2"), ids(events));
    }

    @Test
    @DisplayName("Events of another team with the same type are left out (T05 also publishes on challenges.events)")
    void findProjectableAfter_otherSourceTeam_isLeftOut() {
        // GIVEN
        save("e-t03", "CHALLENGE_COMPLETED", BASE.plusMinutes(1));
        save("e-t05", "T05", "CHALLENGE_COMPLETED", BASE.plusMinutes(2));

        // WHEN
        List<IngestedEvent> events = repository.findProjectableAfter(T03, TYPES, after(START, NIL), BASE.plusHours(1),
                PageRequest.of(0, 10));

        // THEN
        assertEquals(List.of("e-t03"), ids(events));
    }

    @Test
    @DisplayName("Events at or before the checkpoint are not read again")
    void findProjectableAfter_afterCheckpoint_skipsProjectedEvents() {
        // GIVEN
        IngestedEvent projected = save("e-1", "CHALLENGE_COMPLETED", BASE.plusMinutes(1));
        save("e-2", "CHALLENGE_COMPLETED", BASE.plusMinutes(2));

        // WHEN
        List<IngestedEvent> events = repository.findProjectableAfter(T03, TYPES,
                after(projected.getReceivedAt(), projected.getId()),
                BASE.plusHours(1), PageRequest.of(0, 10));

        // THEN
        assertEquals(List.of("e-2"), ids(events));
    }

    @Test
    @DisplayName("Events received at the same instant are split by row id, none lost or repeated")
    void findProjectableAfter_sameReceivedAt_breaksTieById() {
        // GIVEN
        save("e-a", "CHALLENGE_COMPLETED", BASE);
        save("e-b", "CHALLENGE_COMPLETED", BASE);

        // WHEN: two pages of one event, the second one after the first
        List<IngestedEvent> first = repository.findProjectableAfter(T03, TYPES, after(START, NIL), BASE.plusHours(1),
                PageRequest.of(0, 1));
        List<IngestedEvent> second = repository.findProjectableAfter(T03, TYPES,
                after(first.get(0).getReceivedAt(), first.get(0).getId()), BASE.plusHours(1), PageRequest.of(0, 1));
        List<IngestedEvent> third = repository.findProjectableAfter(T03, TYPES,
                after(second.get(0).getReceivedAt(), second.get(0).getId()), BASE.plusHours(1), PageRequest.of(0, 1));

        // THEN: the database orders the ids, so only check both were read once
        assertEquals(Set.of("e-a", "e-b"), Set.of(first.get(0).getEventId(), second.get(0).getEventId()));
        assertTrue(third.isEmpty());
    }

    @Test
    @DisplayName("Events newer than the upper bound wait for the next run")
    void findProjectableAfter_eventAfterUpperBound_isLeftOut() {
        // GIVEN
        save("e-1", "CHALLENGE_COMPLETED", BASE);
        save("e-late", "CHALLENGE_COMPLETED", BASE.plusMinutes(10));

        // WHEN
        List<IngestedEvent> events = repository.findProjectableAfter(T03, TYPES, after(START, NIL), BASE.plusMinutes(5),
                PageRequest.of(0, 10));

        // THEN
        assertEquals(List.of("e-1"), ids(events));
    }
}
