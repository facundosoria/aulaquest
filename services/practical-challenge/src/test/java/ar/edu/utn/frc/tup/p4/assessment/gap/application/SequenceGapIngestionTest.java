package ar.edu.utn.frc.tup.p4.assessment.gap.application;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import ar.edu.utn.frc.tup.p4.assessment.contract.ClientEventEnvelope;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.AssessmentGap;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapCause;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapKind;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapReconciliation;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapRepositoryPort;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapSourcePort;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapStatus;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapVerdictPort;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.ReconciliationOutcome;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SeqRange;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SilenceInterval;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.TrackedGap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SequenceGapIngestionTest {

    private static final Instant NOW = Instant.parse("2026-10-08T10:00:00Z");

    private final UUID sessionId = UUID.randomUUID();
    private final GapRepositoryPort gaps = mock(GapRepositoryPort.class);
    private final GapSourcePort source = mock(GapSourcePort.class);
    private final GapReconciliationService reconciliation = mock(GapReconciliationService.class);
    private final GapVerdictPort verdicts = mock(GapVerdictPort.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private SequenceGapIngestion ingestion(boolean enabled) {
        return new SequenceGapIngestion(gaps, source, reconciliation, verdicts, clock, enabled);
    }

    @Test
    @DisplayName("reports the flag it was built with")
    void reportsTheFlag() {
        assertThat(ingestion(true).enabled()).isTrue();
        assertThat(ingestion(false).enabled()).isFalse();
    }

    @Test
    @DisplayName("a forward jump records the skipped range as an unexplained sequence gap")
    void recordsTheSkippedRange() {
        when(gaps.recordIfAbsent(any())).thenReturn(true);

        ingestion(true).recordForwardJump(sessionId, 20, 25);

        ArgumentCaptor<AssessmentGap> recorded = ArgumentCaptor.forClass(AssessmentGap.class);
        verify(gaps).recordIfAbsent(recorded.capture());
        assertThat(recorded.getValue().sessionId()).isEqualTo(sessionId);
        assertThat(recorded.getValue().kind()).isEqualTo(GapKind.SEQ_GAP);
        assertThat(recorded.getValue().cause()).isEqualTo(GapCause.MISSING_SEQ_RANGE);
        assertThat(recorded.getValue().seqRange()).isEqualTo(new SeqRange(21, 24));
        assertThat(recorded.getValue().detectedAt()).isEqualTo(NOW);
        verify(verdicts).projectUnexplained(recorded.getValue());
    }

    @Test
    @DisplayName("a range that was already recorded projects no second verdict")
    void anAlreadyRecordedRangeProjectsNothing() {
        when(gaps.recordIfAbsent(any())).thenReturn(false);

        ingestion(true).recordForwardJump(sessionId, 20, 25);

        verifyNoInteractions(verdicts);
    }

    @Test
    @DisplayName("a batch entirely inside an open gap is a late fill")
    void aBatchInsideAnOpenGapIsALateFill() {
        AssessmentGap open = openGap(21, 24);
        when(gaps.findBySession(sessionId)).thenReturn(List.of(new TrackedGap(open, GapStatus.UNEXPLAINED)));
        when(source.clientSeqs(sessionId)).thenReturn(List.of(1L, 2L, 25L));

        assertThat(ingestion(true).openGapFilledBy(sessionId, 22, 24)).contains(open);
        assertThat(ingestion(true).openGapFilledBy(sessionId, 21, 24)).contains(open);
    }

    @Test
    @DisplayName("a batch that leaves the gap, a reconciled gap or a heartbeat gap is not a late fill")
    void otherBatchesAreNotLateFills() {
        AssessmentGap open = openGap(21, 24);
        AssessmentGap reconciled = openGap(30, 33);
        AssessmentGap silence = AssessmentGap.heartbeat(sessionId,
                new SilenceInterval(NOW.minusSeconds(120), NOW), NOW);
        when(gaps.findBySession(sessionId)).thenReturn(List.of(new TrackedGap(open, GapStatus.UNEXPLAINED),
                new TrackedGap(reconciled, GapStatus.RECONCILED), new TrackedGap(silence, GapStatus.UNEXPLAINED)));
        when(source.clientSeqs(sessionId)).thenReturn(List.of(1L, 2L, 25L));

        assertThat(ingestion(true).openGapFilledBy(sessionId, 20, 22)).isEmpty();
        assertThat(ingestion(true).openGapFilledBy(sessionId, 23, 25)).isEmpty();
        assertThat(ingestion(true).openGapFilledBy(sessionId, 31, 32)).isEmpty();
        assertThat(ingestion(true).openGapFilledBy(sessionId, 1, 2)).isEmpty();
    }

    @Test
    @DisplayName("seqs that are already stored make the batch a replay, not a late fill")
    void storedSeqsAreNotALateFill() {
        AssessmentGap open = openGap(21, 24);
        when(gaps.findBySession(sessionId)).thenReturn(List.of(new TrackedGap(open, GapStatus.UNEXPLAINED)));
        when(source.clientSeqs(sessionId)).thenReturn(List.of(1L, 2L, 22L, 25L));

        assertThat(ingestion(true).openGapFilledBy(sessionId, 21, 23)).isEmpty();
        assertThat(ingestion(true).openGapFilledBy(sessionId, 23, 24)).contains(open);
    }

    @Test
    @DisplayName("a late fill is handed to the reconciliation service")
    void reconcilesTheLateFill() {
        AssessmentGap open = openGap(21, 24);
        UUID batchId = UUID.randomUUID();
        List<ClientEventEnvelope> events = EventChainFixture.chain(sessionId, 21, 24, "0".repeat(64));
        GapReconciliation verdict = GapReconciliation.of(open.id(), batchId, ReconciliationOutcome.PARTIAL,
                new SeqRange(21, 24), NOW);
        when(reconciliation.reconcile(open.id(), batchId, events)).thenReturn(verdict);

        assertThat(ingestion(true).reconcileLateFill(open, batchId, events)).isEqualTo(verdict);
        verify(verdicts, never()).projectReconciled(any(), any(), any());
    }

    @Test
    @DisplayName("a recovered late fill projects the RECONCILED verdict")
    void aRecoveredFillProjectsTheReconciledVerdict() {
        AssessmentGap open = openGap(21, 24);
        UUID batchId = UUID.randomUUID();
        List<ClientEventEnvelope> events = EventChainFixture.chain(sessionId, 21, 24, "0".repeat(64));
        GapReconciliation verdict = GapReconciliation.of(open.id(), batchId, ReconciliationOutcome.RECOVERED,
                new SeqRange(21, 24), NOW.plusSeconds(1));
        when(reconciliation.reconcile(open.id(), batchId, events)).thenReturn(verdict);

        ingestion(true).reconcileLateFill(open, batchId, events);

        verify(verdicts).projectReconciled(open, batchId, NOW.plusSeconds(1));
    }

    private AssessmentGap openGap(long from, long to) {
        return AssessmentGap.sequence(sessionId, new SeqRange(from, to), NOW);
    }

    @Test
    @DisplayName("a session without gaps has no late fill")
    void noGapsMeansNoLateFill() {
        when(gaps.findBySession(sessionId)).thenReturn(List.of());

        assertThat(ingestion(true).openGapFilledBy(sessionId, 3, 4)).isEmpty();
    }
}
