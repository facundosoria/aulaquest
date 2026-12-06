package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Batch;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Gap;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Session;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.BatchKey;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.ClockEpisode;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Range;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Reference;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Deterministic episodes over bounded complete batch facts, never over chart buckets or timeline pages. */
@SuppressWarnings("PMD.CommentSize")
public final class TelemetryClockEpisodes {
    /** Milliseconds per second, including signed diagnostics. */
    private static final double MILLIS_PER_SECOND = 1000.0;

    /** Utility with no mutable or injectable state. */
    private TelemetryClockEpisodes() { }

    /** Groups full session observations before applying display clipping.
     * @param batches complete bounded accepted batch facts
     * @param gaps known discontinuities
     * @param sessions explicit closure metadata
     * @param visible applied interval
     * @param threshold existing CLOCK_SKEW threshold
     * @param joinWindow maximum sample separation
     * @return full-episode statistics for episodes intersecting the visible range
     */
    public static List<ClockEpisode> project(List<Batch> batches, List<Gap> gaps, List<Session> sessions,
            Range visible, long threshold, Duration joinWindow) {
        List<ClockEpisode> result = new ArrayList<>();
        List<Batch> episode = new ArrayList<>();
        Batch previous = null;
        for (Batch batch : batches.stream().sorted(Comparator.comparing(Batch::sessionId)
                .thenComparing(Batch::acceptedAt).thenComparing(Batch::id)).toList()) {
            boolean abnormal = Math.abs((double) batch.skewMs()) > threshold;
            if (!abnormal || previous != null && split(previous, batch, gaps, sessions, joinWindow)) {
                append(result, episode, visible, threshold, joinWindow);
                episode.clear();
            }
            if (abnormal) {
                episode.add(batch);
            }
            previous = batch;
        }
        append(result, episode, visible, threshold, joinWindow);
        return List.copyOf(result);
    }

    private static boolean split(Batch previous, Batch next, List<Gap> gaps, List<Session> sessions,
            Duration joinWindow) {
        return !previous.sessionId().equals(next.sessionId())
                || Duration.between(previous.acceptedAt(), next.acceptedAt()).compareTo(joinWindow) > 0
                || next.firstSeq() != previous.lastSeq() + 1
                || gaps.stream().anyMatch(gap -> separates(gap, previous, next))
                || sessions.stream().anyMatch(session -> session.id().equals(next.sessionId())
                    && session.endedAt() != null && session.endedAt().isAfter(previous.acceptedAt())
                    && !session.endedAt().isAfter(next.acceptedAt()));
    }

    private static boolean separates(Gap gap, Batch previous, Batch next) {
        if (!gap.sessionId().equals(next.sessionId())) {
            return false;
        }
        return gap.detectedAt().isAfter(previous.acceptedAt()) && !gap.detectedAt().isAfter(next.acceptedAt())
                || gap.from() != null && gap.to() != null && gap.from().isBefore(next.acceptedAt())
                && gap.to().isAfter(previous.acceptedAt());
    }

    private static void append(List<ClockEpisode> result, List<Batch> samples, Range visible,
            long threshold, Duration joinWindow) {
        if (samples.isEmpty() || visible.empty()) {
            return;
        }
        Batch first = samples.getFirst();
        Batch last = samples.getLast();
        if (!first.acceptedAt().isBefore(visible.toTs()) || last.acceptedAt().isBefore(visible.fromTs())) {
            return;
        }
        long minimum = samples.stream().mapToLong(Batch::skewMs).min().orElseThrow();
        long maximum = samples.stream().mapToLong(Batch::skewMs).max().orElseThrow();
        result.add(new ClockEpisode(first.sessionId(), first.acceptedAt(), last.acceptedAt(),
                TelemetryWindow.later(first.acceptedAt(), visible.fromTs()),
                TelemetryWindow.earlier(last.acceptedAt(), visible.toTs()),
                first.acceptedAt().isBefore(visible.fromTs()), !last.acceptedAt().isBefore(visible.toTs()),
                samples.size(), minimum, maximum, Math.max(Math.abs((double) minimum), Math.abs((double) maximum))
                / MILLIS_PER_SECOND, threshold, joinWindow.toSeconds(), first.id(), last.id(), "OBSERVED_SAMPLES_ONLY", null, null));
    }

    /** Adds at most two original event references per episode, without downloading every affected event.
     * @param episodes bounded full-episode projections
     * @param references batch-scoped original event references
     * @return episodes linked to existing authorized evidence detail
     */
    public static List<ClockEpisode> withReferences(List<ClockEpisode> episodes, Map<BatchKey, Reference> references) {
        return episodes.stream().map(value -> new ClockEpisode(value.sessionId(), value.firstSampleAt(), value.lastSampleAt(),
                value.visibleFromTs(), value.visibleToTs(), value.continuesBefore(), value.continuesAfter(), value.affectedBatchCount(),
                value.minSkewMs(), value.maxSkewMs(), value.maxAbsoluteSkewSeconds(), value.thresholdMs(), value.joinWindowSeconds(),
                value.firstBatchId(), value.lastBatchId(), value.boundaryStatus(),
                references.get(new BatchKey(value.sessionId(), value.firstBatchId())),
                references.get(new BatchKey(value.sessionId(), value.lastBatchId())))).toList();
    }
}
