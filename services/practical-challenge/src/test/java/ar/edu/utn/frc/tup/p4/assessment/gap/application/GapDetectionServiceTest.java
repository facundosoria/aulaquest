package ar.edu.utn.frc.tup.p4.assessment.gap.application;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import ar.edu.utn.frc.tup.p4.assessment.gap.domain.AssessmentGap;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapKind;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapRepositoryPort;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapSourcePort;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SeqRange;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SessionWatch;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SilenceInterval;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.support.SessionPropertiesFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Recording of detected gaps, sequence and heartbeat apart. */
class GapDetectionServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-05T12:00:00Z");
    private static final UUID SESSION_ID = UUID.randomUUID();

    private final GapSourcePort source = mock(GapSourcePort.class);
    private final GapRepositoryPort gaps = mock(GapRepositoryPort.class);
    private final GapDetectionService service = new GapDetectionService(source, gaps, new GapDetector(),
            properties());

    @Test
    @DisplayName("Silence: no heartbeat for three intervals records an UNEXPLAINED heartbeat gap")
    void silenceIsRecordedAsHeartbeatGap() {
        Instant lastSignal = NOW.minus(Duration.ofSeconds(60));
        when(source.clientSeqs(SESSION_ID)).thenReturn(List.of());
        when(gaps.recordIfAbsent(any())).thenReturn(true);

        int recorded = service.detect(new SessionWatch(SESSION_ID, lastSignal, 0), NOW);

        ArgumentCaptor<AssessmentGap> captor = ArgumentCaptor.forClass(AssessmentGap.class);
        verify(gaps).recordIfAbsent(captor.capture());
        assertThat(recorded).isEqualTo(1);
        assertThat(captor.getValue().kind()).isEqualTo(GapKind.HEARTBEAT_GAP);
        assertThat(captor.getValue().silence()).isEqualTo(new SilenceInterval(lastSignal, NOW));
        assertThat(captor.getValue().detectedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("Missing seq ranges and silences are recorded as separate gaps")
    void sequenceAndHeartbeatGapsAreSeparate() {
        when(source.clientSeqs(SESSION_ID)).thenReturn(List.of(1L, 2L, 5L));
        when(gaps.recordIfAbsent(any())).thenReturn(true);

        int recorded = service.detect(new SessionWatch(SESSION_ID, NOW.minusSeconds(120), 5), NOW);

        ArgumentCaptor<AssessmentGap> captor = ArgumentCaptor.forClass(AssessmentGap.class);
        verify(gaps, times(2)).recordIfAbsent(captor.capture());
        assertThat(recorded).isEqualTo(2);
        assertThat(captor.getAllValues()).extracting(AssessmentGap::kind)
                .containsExactly(GapKind.SEQ_GAP, GapKind.HEARTBEAT_GAP);
        assertThat(captor.getAllValues().get(0).seqRange()).isEqualTo(new SeqRange(3, 4));
    }

    @Test
    @DisplayName("Gaps already recorded are not counted again")
    void alreadyRecordedGapsAreNotCounted() {
        when(source.clientSeqs(SESSION_ID)).thenReturn(List.of(1L, 3L));
        when(gaps.recordIfAbsent(any())).thenReturn(false);

        assertThat(service.detect(new SessionWatch(SESSION_ID, NOW, 3), NOW)).isZero();
    }

    @Test
    @DisplayName("A healthy session records nothing")
    void healthySessionRecordsNothing() {
        when(source.clientSeqs(SESSION_ID)).thenReturn(List.of(1L, 2L, 3L));

        assertThat(service.detect(new SessionWatch(SESSION_ID, NOW.minusSeconds(10), 3), NOW)).isZero();
        verify(gaps, never()).recordIfAbsent(any());
    }

    private static AssessmentProperties properties() {
        return new AssessmentProperties(Duration.ofMinutes(5), "tpi-assessment", "env:PEPPER", 10,
                Duration.ofHours(1), new AssessmentProperties.Mock(false, Set.of(), Duration.ofHours(2)),
                SessionPropertiesFixture.defaults());
    }
}
