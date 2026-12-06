package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.IntegritySnapshotRetentionSettings;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTelemetryEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** HU118: el barrido calcula el corte con el margen configurado y le pasa el lote a la consulta. */
@ExtendWith(MockitoExtension.class)
class IntegritySnapshotRetentionSweepTest {

    private static final Instant NOW = Instant.parse("2026-10-23T12:00:00Z");

    @Mock
    private AttemptTelemetryEventRepository telemetry;

    @Mock
    private TenantJobOrganizations organizations;

    @Test
    @DisplayName("HU118 CA3: el corte es el instante del barrido menos los dias de app.retention.integrity-snapshot-days")
    void theCutoffIsTheConfiguredMarginBeforeNow() {
        when(organizations.findAll()).thenReturn(List.of(TestOrganizations.PRIMARY));
        when(telemetry.purgeResolvedSnapshots(TestOrganizations.PRIMARY, Instant.parse("2026-09-23T12:00:00Z"), NOW, 50))
                .thenReturn(7);
        final IntegritySnapshotRetentionSweep sweep = new IntegritySnapshotRetentionSweep(telemetry,
                Clock.fixed(NOW, ZoneOffset.UTC), new IntegritySnapshotRetentionSettings(30, 50), organizations);

        assertThat(sweep.purgeExpired()).isEqualTo(7);
    }
}
