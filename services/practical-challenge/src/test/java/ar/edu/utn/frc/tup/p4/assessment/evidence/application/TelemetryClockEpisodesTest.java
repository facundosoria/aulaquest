package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Batch;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Gap;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Session;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Range;
import org.junit.jupiter.api.Test;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import static ar.edu.utn.frc.tup.p4.assessment.evidence.TelemetryFixtures.START;
import static org.assertj.core.api.Assertions.assertThat;

class TelemetryClockEpisodesTest {
    private final UUID session = UUID.randomUUID();
    private final Range full = new Range(START, START.plusSeconds(3600));

    @Test
    void sustainedEpisodeHasUniqueBatchStatisticsStableAcrossZoom() {
        List<Batch> batches = new ArrayList<>();
        for (int index = 0; index < 30; index++) {
            batches.add(batch(session, index * 20, -6000 - index, index + 1));
        }
        var fullEpisode = project(batches, full).getFirst();
        var zoomEpisode = project(batches, new Range(START.plusSeconds(100), START.plusSeconds(200))).getFirst();
        assertThat(fullEpisode.affectedBatchCount()).isEqualTo(30);
        assertThat(fullEpisode.minSkewMs()).isEqualTo(-6029);
        assertThat(fullEpisode.maxSkewMs()).isEqualTo(-6000);
        assertThat(fullEpisode.maxAbsoluteSkewSeconds()).isEqualTo(6.029);
        assertThat(zoomEpisode.firstBatchId()).isEqualTo(fullEpisode.firstBatchId());
        assertThat(zoomEpisode.affectedBatchCount()).isEqualTo(30);
        assertThat(zoomEpisode.continuesBefore()).isTrue();
        assertThat(zoomEpisode.continuesAfter()).isTrue();
        assertThat(zoomEpisode.visibleFromTs()).isEqualTo(START.plusSeconds(100));
        assertThat(zoomEpisode.visibleToTs()).isEqualTo(START.plusSeconds(200));
    }

    @Test
    void normalSampleSilenceSessionAndSequenceDiscontinuitySplitEpisodes() {
        UUID other = UUID.randomUUID();
        var batches = List.of(batch(session, 1, 6001, 1), batch(session, 2, 5000, 2),
                batch(session, 3, 6001, 3), batch(session, 200, 6001, 4),
                batch(session, 201, -7000, 8), batch(other, 202, 7000, 1));
        assertThat(project(batches, full)).hasSize(5).allMatch(episode -> episode.affectedBatchCount() == 1);
        assertThat(project(List.of(batch(session, 1, 0, 1)), full)).isEmpty();
    }

    @Test
    void knownGapAndSessionClosureSplitEvenConsecutiveBatches() {
        var batches = List.of(batch(session, 1, 6001, 1), batch(session, 3, 6001, 2), batch(session, 5, 6001, 3));
        var gap = new Gap(session, UUID.randomUUID(), "SEQ_GAP", null, null, START.plusSeconds(2), 1L, 2L,
                "PARTIAL", null, null);
        var closed = new Session(session, START, START.plusSeconds(4), "ENDED", "OFFLINE");
        assertThat(TelemetryClockEpisodes.project(batches, List.of(gap), List.of(closed), full, 5000,
                Duration.ofMinutes(2))).hasSize(3);
    }

    @Test
    void sameTimestampTieBreakLateFillAndHalfOpenEdgesRemainDeterministic() {
        UUID firstId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID secondId = UUID.fromString("00000000-0000-0000-0000-000000000002");
        Batch first = new Batch(session, firstId, START.plusSeconds(1), -9000, 1, 1);
        Batch second = new Batch(session, secondId, START.plusSeconds(1), 7000, 2, 2);
        assertThat(project(List.of(second, first), full).getFirst().affectedBatchCount()).isEqualTo(2);
        assertThat(project(List.of(first), new Range(START, START.plusSeconds(1)))).isEmpty();
        assertThat(project(List.of(first), new Range(START.plusSeconds(1), START.plusSeconds(2)))).hasSize(1);
        assertThat(project(List.of(first), new Range(START, START))).isEmpty();
        // A later accepted late-fill is a new durable batch, not a retry; it must not invent continuity.
        assertThat(project(List.of(first, second, batch(session, 2, Long.MIN_VALUE, 1)), full)).hasSize(2);
    }

    private List<ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.ClockEpisode> project(
            List<Batch> batches, Range visible) {
        return TelemetryClockEpisodes.project(batches, List.of(), List.of(), visible, 5000, Duration.ofMinutes(2));
    }

    private Batch batch(UUID owner, int seconds, long skew, long sequence) {
        return new Batch(owner, UUID.randomUUID(), START.plusSeconds(seconds), skew, sequence, sequence);
    }
}
