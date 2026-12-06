package ar.edu.utn.frc.tup.p4.assessment.gap.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Invariants of the gap domain values. */
class GapDomainTest {

    private static final Instant NOW = Instant.parse("2026-10-05T12:00:00Z");
    private static final UUID SESSION_ID = UUID.randomUUID();

    @Test
    @DisplayName("A gap is UNEXPLAINED unless a RECOVERED reconciliation exists")
    void statusIsDerivedFromRecoveredOutcomesOnly() {
        assertThat(GapStatus.derive(List.of())).isEqualTo(GapStatus.UNEXPLAINED);
        assertThat(GapStatus.derive(List.of(ReconciliationOutcome.PARTIAL,
                ReconciliationOutcome.REJECTED_ALTERED))).isEqualTo(GapStatus.UNEXPLAINED);
        assertThat(GapStatus.derive(List.of(ReconciliationOutcome.PARTIAL, ReconciliationOutcome.RECOVERED)))
                .isEqualTo(GapStatus.RECONCILED);
    }

    @Test
    @DisplayName("Sequence and heartbeat gaps carry only their own interval and cause")
    void factoriesBuildTheRightShape() {
        AssessmentGap sequence = AssessmentGap.sequence(SESSION_ID, new SeqRange(21, 24), NOW);
        AssessmentGap heartbeat = AssessmentGap.heartbeat(SESSION_ID,
                new SilenceInterval(NOW.minusSeconds(60), NOW), NOW);

        assertThat(sequence.kind()).isEqualTo(GapKind.SEQ_GAP);
        assertThat(sequence.cause()).isEqualTo(GapCause.MISSING_SEQ_RANGE);
        assertThat(sequence.silence()).isNull();
        assertThat(heartbeat.kind()).isEqualTo(GapKind.HEARTBEAT_GAP);
        assertThat(heartbeat.cause()).isEqualTo(GapCause.HEARTBEAT_SILENCE);
        assertThat(heartbeat.seqRange()).isNull();
    }

    @Test
    @DisplayName("A gap whose interval does not match its kind is rejected")
    void mismatchedShapeIsRejected() {
        SeqRange range = new SeqRange(1, 2);
        SilenceInterval silence = new SilenceInterval(NOW, NOW);

        assertThatThrownBy(() -> new AssessmentGap(UUID.randomUUID(), SESSION_ID, GapKind.SEQ_GAP, null, silence,
                GapCause.MISSING_SEQ_RANGE, NOW)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AssessmentGap(UUID.randomUUID(), SESSION_ID, GapKind.HEARTBEAT_GAP, range,
                silence, GapCause.HEARTBEAT_SILENCE, NOW)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({"0, 3", "5, 4"})
    @DisplayName("A seq range needs 1 <= from <= to")
    void invalidSeqRangesAreRejected(long from, long to) {
        assertThatThrownBy(() -> new SeqRange(from, to)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("A seq range knows its length and members")
    void seqRangeHelpers() {
        SeqRange range = new SeqRange(21, 24);

        assertThat(range.length()).isEqualTo(4);
        assertThat(range.contains(21)).isTrue();
        assertThat(range.contains(24)).isTrue();
        assertThat(range.contains(25)).isFalse();
        assertThat(range.contains(20)).isFalse();
    }

    @Test
    @DisplayName("A silence cannot end before it starts")
    void silenceBoundsAreValidated() {
        assertThatThrownBy(() -> new SilenceInterval(NOW, NOW.minusSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Only a REJECTED_ALTERED reconciliation comes without a recovered range")
    void reconciliationRangeMatchesOutcome() {
        UUID gapId = UUID.randomUUID();
        UUID batchId = UUID.randomUUID();

        assertThatThrownBy(() -> GapReconciliation.of(gapId, batchId, ReconciliationOutcome.RECOVERED, null, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GapReconciliation.of(gapId, batchId, ReconciliationOutcome.REJECTED_ALTERED,
                new SeqRange(1, 1), NOW)).isInstanceOf(IllegalArgumentException.class);
        assertThat(GapReconciliation.of(gapId, batchId, ReconciliationOutcome.REJECTED_ALTERED, null, NOW)
                .recovered()).isNull();
    }
}
