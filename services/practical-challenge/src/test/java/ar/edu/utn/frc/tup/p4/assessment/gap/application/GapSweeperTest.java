package ar.edu.utn.frc.tup.p4.assessment.gap.application;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapSourcePort;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SessionWatch;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The periodic gap sweep. */
class GapSweeperTest {

    private static final Instant NOW = Instant.parse("2026-10-05T12:00:00Z");

    private final GapSourcePort source = mock(GapSourcePort.class);
    private final GapDetectionService detection = mock(GapDetectionService.class);
    private final GapSweeper sweeper = new GapSweeper(source, detection, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    @DisplayName("Every active session is checked, and one failure does not stop the others")
    void checksEverySessionAndIsolatesFailures() {
        SessionWatch failing = new SessionWatch(UUID.randomUUID(), NOW, 1);
        SessionWatch healthy = new SessionWatch(UUID.randomUUID(), NOW, 1);
        when(source.activeSessions()).thenReturn(List.of(failing, healthy));
        when(detection.detect(failing, NOW)).thenThrow(new IllegalStateException("boom"));

        sweeper.sweepGaps();

        verify(detection).detect(failing, NOW);
        verify(detection).detect(healthy, NOW);
    }
}
