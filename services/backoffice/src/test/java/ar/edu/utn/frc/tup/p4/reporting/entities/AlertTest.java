package ar.edu.utn.frc.tup.p4.reporting.entities;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Unit tests for the lifecycle defaults of {@link Alert}.
 */
@Tag("unit")
@DisplayName("Unit tests for Alert")
class AlertTest {

    @Test
    @DisplayName("onPrePersist: a fresh alert receives id, trigger timestamp and ACTIVE status")
    void onPrePersist_freshAlert_fillsDefaults() {
        // GIVEN
        final Alert alert = new Alert();

        // WHEN
        alert.onPrePersist();

        // THEN
        assertNotNull(alert.getId());
        assertNotNull(alert.getTriggeredAt());
        assertEquals(AlertStatus.ACTIVE, alert.getStatus());
    }

    @Test
    @DisplayName("onPrePersist: an already populated alert keeps its id, timestamp and status")
    void onPrePersist_populatedAlert_keepsExistingValues() {
        // GIVEN
        final UUID id = UUID.randomUUID();
        final OffsetDateTime triggeredAt = OffsetDateTime.now(ZoneOffset.UTC).minusDays(1);
        final Alert alert = new Alert();
        alert.setId(id);
        alert.setTriggeredAt(triggeredAt);
        alert.setStatus(AlertStatus.RESOLVED);

        // WHEN
        alert.onPrePersist();

        // THEN
        assertEquals(id, alert.getId());
        assertEquals(triggeredAt, alert.getTriggeredAt());
        assertEquals(AlertStatus.RESOLVED, alert.getStatus());
    }

    @Test
    @DisplayName("onPrePersist: a partial alert keeps the fields already set and fills only the missing status")
    void onPrePersist_partialAlert_fillsOnlyMissingStatus() {
        // GIVEN
        final UUID id = UUID.randomUUID();
        final OffsetDateTime triggeredAt = OffsetDateTime.now(ZoneOffset.UTC).minusHours(2);
        final Alert alert = new Alert();
        alert.setId(id);
        alert.setTriggeredAt(triggeredAt);
        alert.setStatus(null);

        // WHEN
        alert.onPrePersist();

        // THEN
        assertEquals(id, alert.getId());
        assertEquals(triggeredAt, alert.getTriggeredAt());
        assertEquals(AlertStatus.ACTIVE, alert.getStatus());
    }

    @Test
    @DisplayName("durationMinutes, notifiedAt and notifiedBy getters and setters work as expected")
    void gettersAndSetters_durationAndNotification_storesValues() {
        // GIVEN
        final Alert alert = new Alert();
        final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        // WHEN
        alert.setDurationMinutes(30);
        alert.setNotifiedAt(now);
        alert.setNotifiedBy("admin-1");

        // THEN
        assertEquals(30, alert.getDurationMinutes());
        assertEquals(now, alert.getNotifiedAt());
        assertEquals("admin-1", alert.getNotifiedBy());
    }
}
