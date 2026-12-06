package ar.edu.utn.frc.tup.p4.assessment.gap.application;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import ar.edu.utn.frc.tup.p4.assessment.contract.ClientEventEnvelope;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.AssessmentGap;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapKind;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapReconciliation;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapRepositoryPort;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapSourcePort;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapStatus;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapVerdictPort;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.ReconciliationOutcome;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SeqRange;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.TrackedGap;

/**
 * Entry point of the batch ingestion into the gap module (ING-006). The append adapter calls it,
 * inside its own transaction, when a batch does not continue the stored client chain. Everything
 * here is behind {@code app.assessment.gap.accept-sequence-gaps}: with the flag off the adapter
 * never calls it and keeps rejecting forward jumps as {@code CHAIN_BREAK} and old seqs as
 * {@code REPLAY}.
 *
 * <p>The class writes only through the append-only {@link GapRepositoryPort}; it never touches the
 * session or the evidence tables, which stay with the append adapter.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class SequenceGapIngestion {

    /** Append-only gap store. */
    private final GapRepositoryPort gaps;

    /** Read-only stored evidence, to tell a late fill from a replay. */
    private final GapSourcePort source;

    /** Checks a late fill against the gap and appends the verdict. */
    private final GapReconciliationService reconciliation;

    /** Projection of the gap state into the SERVER stream. */
    private final GapVerdictPort verdicts;

    /** Time source of the detection moment. */
    private final Clock clock;

    /** Whether ingestion accepts forward jumps and late fills. */
    private final boolean acceptSequenceGaps;

    /**
     * Creates the service.
     *
     * @param gapRepository append-only gap store
     * @param gapSource read-only stored evidence
     * @param gapReconciliation reconciliation of late fills
     * @param gapVerdicts projection of the gap state as {@code GAP_VERDICT} events
     * @param timeSource time source
     * @param acceptGaps value of {@code app.assessment.gap.accept-sequence-gaps}
     */
    public SequenceGapIngestion(GapRepositoryPort gapRepository, GapSourcePort gapSource,
            GapReconciliationService gapReconciliation, GapVerdictPort gapVerdicts, Clock timeSource,
            @Value("${app.assessment.gap.accept-sequence-gaps:false}") boolean acceptGaps) {
        this.gaps = gapRepository;
        this.source = gapSource;
        this.reconciliation = gapReconciliation;
        this.verdicts = gapVerdicts;
        this.clock = timeSource;
        this.acceptSequenceGaps = acceptGaps;
    }

    /**
     * Tells whether ingestion accepts sequence gaps.
     *
     * @return the configured flag
     */
    public boolean enabled() {
        return acceptSequenceGaps;
    }

    /**
     * Records the seqs skipped by an accepted batch as an UNEXPLAINED sequence gap. Recording is
     * idempotent: the same range of a session is stored once.
     *
     * @param sessionId session whose batch jumped forward
     * @param lastClientSeq highest client seq stored before the batch
     * @param firstSeq first seq of the accepted batch, greater than {@code lastClientSeq + 1}
     * @return true when the gap was new
     */
    public boolean recordForwardJump(UUID sessionId, long lastClientSeq, long firstSeq) {
        AssessmentGap gap = AssessmentGap.sequence(sessionId, new SeqRange(lastClientSeq + 1, firstSeq - 1),
                clock.instant());
        boolean recorded = gaps.recordIfAbsent(gap);
        if (recorded) {
            verdicts.projectUnexplained(gap);
        }
        return recorded;
    }

    /**
     * Finds the open gap that a batch fills late. A batch is a late fill when its whole seq range
     * lies inside one UNEXPLAINED sequence gap and none of those seqs is stored yet; anything else
     * with an old seq stays a replay.
     *
     * @param sessionId session of the batch
     * @param firstSeq first seq of the batch
     * @param lastSeq last seq of the batch
     * @return the gap the batch fills, empty when the batch is a replay
     */
    public Optional<AssessmentGap> openGapFilledBy(UUID sessionId, long firstSeq, long lastSeq) {
        Optional<AssessmentGap> open = gaps.findBySession(sessionId).stream()
                .filter(tracked -> tracked.status() == GapStatus.UNEXPLAINED)
                .map(TrackedGap::gap)
                .filter(gap -> gap.kind() == GapKind.SEQ_GAP)
                .filter(gap -> gap.seqRange().contains(firstSeq) && gap.seqRange().contains(lastSeq))
                .findFirst();
        if (open.isPresent() && source.clientSeqs(sessionId).stream()
                .anyMatch(stored -> stored >= firstSeq && stored <= lastSeq)) {
            return Optional.empty();
        }
        return open;
    }

    /**
     * Checks the events of a stored late fill against its gap, appends the reconciliation and, when
     * the whole range was recovered, the RECONCILED {@code GAP_VERDICT}. Call it in
     * the transaction that stored the events: the neighbours of the gap are read from the store.
     *
     * @param gap the open gap the batch fills
     * @param batchId batch that carried the late events
     * @param lateEvents the events of the batch
     * @return the stored reconciliation
     */
    public GapReconciliation reconcileLateFill(AssessmentGap gap, UUID batchId,
            List<ClientEventEnvelope> lateEvents) {
        GapReconciliation stored = reconciliation.reconcile(gap.id(), batchId, lateEvents);
        if (stored.outcome() == ReconciliationOutcome.RECOVERED) {
            verdicts.projectReconciled(gap, batchId, stored.recordedAt());
        }
        return stored;
    }
}
