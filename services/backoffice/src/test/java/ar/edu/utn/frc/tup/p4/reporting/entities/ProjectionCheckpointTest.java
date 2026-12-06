package ar.edu.utn.frc.tup.p4.reporting.entities;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Checks the projector position entity (#305, V26).
 */
class ProjectionCheckpointTest {

    @Test
    @DisplayName("The initial checkpoint sits before every event: epoch and the nil UUID")
    void initial_projectorName_startsBeforeEveryEvent() {
        // WHEN
        ProjectionCheckpoint checkpoint = ProjectionCheckpoint.initial("cohort-read-model");

        // THEN
        assertEquals("cohort-read-model", checkpoint.getProjector());
        assertEquals(OffsetDateTime.of(1970, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC), checkpoint.getLastReceivedAt());
        assertEquals(new UUID(0L, 0L), checkpoint.getLastEventRowId());
        assertNull(checkpoint.getUpdatedAt());
    }

    @Test
    @DisplayName("Persisting or updating stamps updatedAt with the current UTC instant")
    void stampUpdatedAt_beforeWrite_setsCurrentUtcInstant() {
        // GIVEN
        ProjectionCheckpoint checkpoint = ProjectionCheckpoint.initial("cohort-read-model");
        OffsetDateTime before = OffsetDateTime.now(ZoneOffset.UTC);

        // WHEN
        checkpoint.stampUpdatedAt();

        // THEN
        assertNotNull(checkpoint.getUpdatedAt());
        assertEquals(ZoneOffset.UTC, checkpoint.getUpdatedAt().getOffset());
        assertFalse(checkpoint.getUpdatedAt().isBefore(before));
    }
}
