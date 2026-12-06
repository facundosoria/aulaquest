package ar.edu.utn.frc.tup.p4.reporting.entities;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

@Tag("unit")
@DisplayName("Unit tests for ExportJob")
class ExportJobTest {

    @Test
    @DisplayName("prePersist with empty fields assigns id, timestamps and default format and status")
    void prePersist_nullFields_initializesDefaults() {
        // GIVEN: the format and status field initializers are overridden to null
        ExportJob job = new ExportJob();
        job.setFormat(null);
        job.setStatus(null);

        // WHEN
        job.prePersist();

        // THEN
        assertNotNull(job.getId());
        assertNotNull(job.getCreatedAt());
        assertEquals(job.getCreatedAt().plusHours(ExportJob.EXPIRATION_HOURS), job.getExpiresAt());
        assertEquals(ExportFormat.CSV, job.getFormat());
        assertEquals(ExportStatus.PENDING, job.getStatus());
    }

    @Test
    @DisplayName("prePersist with fields already set keeps every existing value")
    void prePersist_prefilledFields_keepsExistingValues() {
        // GIVEN
        UUID id = UUID.randomUUID();
        OffsetDateTime createdAt = OffsetDateTime.now(ZoneOffset.UTC).minusHours(3);
        OffsetDateTime expiresAt = createdAt.plusHours(2);
        ExportJob job = new ExportJob();
        job.setId(id);
        job.setCreatedAt(createdAt);
        job.setExpiresAt(expiresAt);
        job.setFormat(ExportFormat.CSV);
        job.setStatus(ExportStatus.COMPLETED);

        // WHEN
        job.prePersist();

        // THEN
        assertSame(id, job.getId());
        assertSame(createdAt, job.getCreatedAt());
        assertSame(expiresAt, job.getExpiresAt());
        assertEquals(ExportFormat.CSV, job.getFormat());
        assertEquals(ExportStatus.COMPLETED, job.getStatus());
    }

    @Test
    @DisplayName("prePersist with only the format missing defaults it but keeps the status")
    void prePersist_onlyFormatNull_keepsStatusAndDefaultsFormat() {
        // GIVEN
        ExportJob job = new ExportJob();
        job.setFormat(null);
        job.setStatus(ExportStatus.PROCESSING);

        // WHEN
        job.prePersist();

        // THEN
        assertEquals(ExportFormat.CSV, job.getFormat());
        assertEquals(ExportStatus.PROCESSING, job.getStatus());
    }

    @Test
    @DisplayName("prePersist with an explicit expiry and no createdAt keeps the expiry")
    void prePersist_nullCreatedAtWithExplicitExpiry_keepsExpiry() {
        // GIVEN
        OffsetDateTime expiresAt = OffsetDateTime.now(ZoneOffset.UTC).plusHours(5);
        ExportJob job = new ExportJob();
        job.setCreatedAt(null);
        job.setExpiresAt(expiresAt);

        // WHEN
        job.prePersist();

        // THEN
        assertNotNull(job.getCreatedAt());
        assertSame(expiresAt, job.getExpiresAt());
    }
}
