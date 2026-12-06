package ar.edu.utn.frc.tup.p4.reporting.repositories;

import ar.edu.utn.frc.tup.p4.reporting.entities.IngestionCounter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the per-team counter row behind the freshness report (S7, HU08/HU10).
 */
@DataJpaTest
class IngestionCounterRepositoryTest {

    @Autowired
    private IngestionCounterRepository repository;

    @Test
    @DisplayName("New counter starts at zero and without last event")
    void saveAndFlush_newCounter_startsAtZeroWithoutLastEvent() {
        // GIVEN
        repository.saveAndFlush(IngestionCounter.emptyFor("T02"));

        // WHEN
        IngestionCounter counter = repository.findById("T02").orElseThrow();

        // THEN
        assertEquals(0, counter.getEventsProcessed());
        assertEquals(0, counter.getDuplicatesDiscarded());
        assertEquals(0, counter.getDeadLettered());
        assertNull(counter.getLastEventAt());
    }

    @Test
    @DisplayName("Counters and last event are updated on the same team row")
    void saveAndFlush_existingTeam_updatesSameRow() {
        // GIVEN
        repository.saveAndFlush(IngestionCounter.emptyFor("T03"));
        OffsetDateTime lastEventAt = OffsetDateTime.of(2026, 9, 26, 12, 0, 0, 0, ZoneOffset.UTC);
        IngestionCounter counter = repository.findById("T03").orElseThrow();
        counter.setEventsProcessed(5);
        counter.setDuplicatesDiscarded(2);
        counter.setDeadLettered(1);
        counter.setLastEventAt(lastEventAt);

        // WHEN
        repository.saveAndFlush(counter);

        // THEN
        IngestionCounter reloaded = repository.findById("T03").orElseThrow();
        assertEquals(1, repository.count());
        assertEquals(5, reloaded.getEventsProcessed());
        assertEquals(2, reloaded.getDuplicatesDiscarded());
        assertEquals(1, reloaded.getDeadLettered());
        assertTrue(lastEventAt.isEqual(reloaded.getLastEventAt()));
    }

    @Test
    @DisplayName("Freshness report retrieves teams sorted by code")
    void findAllByOrderBySourceTeamAsc_severalTeams_returnsSortedByTeam() {
        // GIVEN
        repository.saveAndFlush(IngestionCounter.emptyFor("T03"));
        repository.saveAndFlush(IngestionCounter.emptyFor("T02"));

        // WHEN
        List<IngestionCounter> counters = repository.findAllByOrderBySourceTeamAsc();

        // THEN
        assertEquals(List.of("T02", "T03"), counters.stream().map(IngestionCounter::getSourceTeam).toList());
    }

    @Test
    @DisplayName("Increment processed adds one and updates last event without touching other counters")
    void incrementProcessed_existingTeam_addsOneAndMovesLastEvent() {
        // GIVEN
        repository.saveAndFlush(IngestionCounter.emptyFor("T03"));
        OffsetDateTime receivedAt = OffsetDateTime.of(2026, 9, 26, 12, 0, 0, 0, ZoneOffset.UTC);

        // WHEN
        int updated = repository.incrementProcessed("T03", receivedAt);
        repository.incrementProcessed("T03", receivedAt.plusMinutes(1));

        // THEN
        IngestionCounter counter = repository.findById("T03").orElseThrow();
        assertEquals(1, updated);
        assertEquals(2, counter.getEventsProcessed());
        assertEquals(0, counter.getDuplicatesDiscarded());
        assertEquals(0, counter.getDeadLettered());
        assertTrue(receivedAt.plusMinutes(1).isEqual(counter.getLastEventAt()));
    }

    @Test
    @DisplayName("Duplicates and dead letter increments add to their own columns without modifying last event")
    void incrementDuplicatesAndDeadLettered_existingTeam_addOneEachWithoutLastEvent() {
        // GIVEN
        repository.saveAndFlush(IngestionCounter.emptyFor("T02"));

        // WHEN
        repository.incrementDuplicates("T02");
        repository.incrementDeadLettered("T02");
        repository.incrementDeadLettered("T02");

        // THEN
        IngestionCounter counter = repository.findById("T02").orElseThrow();
        assertEquals(0, counter.getEventsProcessed());
        assertEquals(1, counter.getDuplicatesDiscarded());
        assertEquals(2, counter.getDeadLettered());
        assertNull(counter.getLastEventAt());
    }

    @Test
    @DisplayName("Incrementing non-existing team counter updates zero rows")
    void incrementDuplicates_unknownTeam_updatesNothing() {
        // WHEN
        int updated = repository.incrementDuplicates("T99");

        // THEN
        assertEquals(0, updated);
        assertEquals(0, repository.count());
    }

}
