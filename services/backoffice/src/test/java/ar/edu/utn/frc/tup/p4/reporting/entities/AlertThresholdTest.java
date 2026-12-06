package ar.edu.utn.frc.tup.p4.reporting.entities;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for the lifecycle timestamps of {@link AlertThreshold}.
 */
@Tag("unit")
@DisplayName("Unit tests for AlertThreshold")
class AlertThresholdTest {

    @Test
    @DisplayName("onPrePersist: a fresh threshold receives id, creation and update timestamps")
    void onPrePersist_freshThreshold_fillsIdAndTimestamps() {
        // GIVEN
        final AlertThreshold threshold = new AlertThreshold();

        // WHEN
        threshold.onPrePersist();

        // THEN
        assertNotNull(threshold.getId());
        assertNotNull(threshold.getCreatedAt());
        assertEquals(threshold.getCreatedAt(), threshold.getUpdatedAt());
    }

    @Test
    @DisplayName("onPrePersist: an existing threshold keeps its id and creation timestamp and refreshes updatedAt")
    void onPrePersist_existingThreshold_keepsIdAndCreation() {
        // GIVEN
        final UUID id = UUID.randomUUID();
        final OffsetDateTime createdAt = OffsetDateTime.now(ZoneOffset.UTC).minusDays(2);
        final AlertThreshold threshold = new AlertThreshold();
        threshold.setId(id);
        threshold.setCreatedAt(createdAt);

        // WHEN
        threshold.onPrePersist();

        // THEN
        assertEquals(id, threshold.getId());
        assertEquals(createdAt, threshold.getCreatedAt());
        assertNotNull(threshold.getUpdatedAt());
    }

    @Test
    @DisplayName("onPreUpdate: refreshes the update timestamp in UTC")
    void onPreUpdate_threshold_refreshesUpdatedAt() {
        // GIVEN
        final OffsetDateTime previous = OffsetDateTime.now(ZoneOffset.UTC).minusDays(5);
        final AlertThreshold threshold = new AlertThreshold();
        threshold.setUpdatedAt(previous);

        // WHEN
        threshold.onPreUpdate();

        // THEN
        assertNotNull(threshold.getUpdatedAt());
        assertTrue(threshold.getUpdatedAt().isAfter(previous));
    }

    @Test
    @DisplayName("onPreUpdate: a null update timestamp is populated")
    void onPreUpdate_nullUpdatedAt_setsTimestamp() {
        // GIVEN
        final AlertThreshold threshold = new AlertThreshold();
        threshold.setUpdatedAt(null);

        // WHEN
        threshold.onPreUpdate();

        // THEN
        assertNotNull(threshold.getUpdatedAt());
    }

    @Test
    @DisplayName("onPrePersist: an existing id with null createdAt sets createdAt and updatedAt together")
    void onPrePersist_existingIdNullCreatedAt_setsBothTimestamps() {
        // GIVEN
        final UUID id = UUID.randomUUID();
        final AlertThreshold threshold = new AlertThreshold();
        threshold.setId(id);
        threshold.setCreatedAt(null);

        // WHEN
        threshold.onPrePersist();

        // THEN
        assertEquals(id, threshold.getId());
        assertNotNull(threshold.getCreatedAt());
        assertEquals(threshold.getCreatedAt(), threshold.getUpdatedAt());
    }

    @Test
    @DisplayName("durationMinutes getter and setter store expected value")
    void gettersAndSetters_durationMinutes_storesValue() {
        // GIVEN
        final AlertThreshold threshold = new AlertThreshold();

        // WHEN
        threshold.setDurationMinutes(45);

        // THEN
        assertEquals(45, threshold.getDurationMinutes());
    }
}
