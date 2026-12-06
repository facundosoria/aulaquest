package ar.edu.utn.frc.tup.p4.assessment.gap.application;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SeqRange;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SilenceInterval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Pure detection of missing seq ranges and heartbeat silences (ING-006). */
class GapDetectorTest {

    private static final Duration INTERVAL = Duration.ofSeconds(20);
    private static final Instant LAST_SIGNAL = Instant.parse("2026-10-05T12:00:00Z");

    private final GapDetector detector = new GapDetector();

    @Test
    @DisplayName("A batch beyond the expected seq leaves the skipped range missing")
    void detectsTheRangeBetweenReceivedSeqs() {
        List<Long> seqs = List.of(18L, 19L, 20L, 25L, 26L);

        assertThat(detector.missingRanges(List.of(1L, 2L), 2)).isEmpty();
        assertThat(detector.missingRanges(prefixedWith(17, seqs), 26)).containsExactly(new SeqRange(21, 24));
    }

    @Test
    @DisplayName("Several holes, a missing start and a missing tail are separate ranges")
    void detectsEveryContiguousHole() {
        assertThat(detector.missingRanges(List.of(3L, 4L, 6L, 9L), 11)).containsExactly(
                new SeqRange(1, 2), new SeqRange(5, 5), new SeqRange(7, 8), new SeqRange(10, 11));
    }

    @Test
    @DisplayName("No events and no head means no gap")
    void emptyStreamHasNoGap() {
        assertThat(detector.missingRanges(List.of(), 0)).isEmpty();
        assertThat(detector.missingRanges(List.of(), 3)).containsExactly(new SeqRange(1, 3));
    }

    @Test
    @DisplayName("Unsorted or repeated seqs are rejected")
    void unsortedSeqsAreRejected() {
        assertThatThrownBy(() -> detector.missingRanges(List.of(2L, 1L), 2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> detector.missingRanges(List.of(1L, 1L), 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Silence: three missed intervals yield an unexplained silence interval")
    void silenceAtTheOfflineThreshold() {
        Instant now = LAST_SIGNAL.plus(INTERVAL.multipliedBy(3));

        assertThat(detector.silence(LAST_SIGNAL, now, INTERVAL))
                .contains(new SilenceInterval(LAST_SIGNAL, now));
    }

    @Test
    @DisplayName("Silence shorter than three intervals, or no signal yet, is not a gap")
    void noSilenceBelowTheThreshold() {
        Instant now = LAST_SIGNAL.plus(INTERVAL.multipliedBy(3)).minusMillis(1);

        assertThat(detector.silence(LAST_SIGNAL, now, INTERVAL)).isEmpty();
        assertThat(detector.silence(null, now, INTERVAL)).isEmpty();
    }

    private static List<Long> prefixedWith(long upTo, List<Long> tail) {
        List<Long> seqs = new ArrayList<>();
        for (long seq = 1; seq <= upTo; seq++) {
            seqs.add(seq);
        }
        seqs.addAll(tail);
        return seqs;
    }
}
