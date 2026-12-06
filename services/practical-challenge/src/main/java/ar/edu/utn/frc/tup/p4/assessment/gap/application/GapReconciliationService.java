package ar.edu.utn.frc.tup.p4.assessment.gap.application;

import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventHasher;
import ar.edu.utn.frc.tup.p4.assessment.contract.ClientEventEnvelope;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.AssessmentGap;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.ChainLink;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapKind;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapReconciliation;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapRepositoryPort;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapSourcePort;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapStatus;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.ReconciliationOutcome;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SeqRange;

/**
 * Reconciles an UNEXPLAINED sequence gap with late-arriving events (ING-006). The verdict is
 * appended as a reconciliation linked to the gap; the gap row itself is never changed, so the
 * history of the detection survives (CON-108 "no update in place").
 *
 * <ul>
 *   <li>{@code RECOVERED}: the whole range arrived and the hash chain is intact, including the
 *       links to the stored events right before and after the range. The gap becomes RECONCILED.</li>
 *   <li>{@code PARTIAL}: the events are intact but cover only part of the range, or a neighbour is
 *       unknown so the continuity cannot be proven. The gap stays UNEXPLAINED.</li>
 *   <li>{@code REJECTED_ALTERED}: a payload or event hash is wrong, a seq repeats, or a link to a
 *       present neighbour does not match. The gap stays UNEXPLAINED.</li>
 * </ul>
 *
 * <p>A fill does not have to fit one batch. When the batch alone is intact but incomplete, the events
 * already stored inside the range (from earlier batches, and this one, which the caller stores
 * first) are checked together: the gap is RECOVERED as soon as the stored events cover the whole
 * range and link to both neighbours. Each reconciliation row is still one verdict per batch.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class GapReconciliationService {

    /** First seq of a client stream; the event before it is the genesis hash (CON-002). */
    private static final long FIRST_SEQ = 1L;

    /** Append-only gap store. */
    private final GapRepositoryPort gaps;

    /** Read-only stored evidence. */
    private final GapSourcePort source;

    /** Time source. */
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param gapRepository append-only gap store
     * @param gapSource read-only stored evidence
     * @param timeSource time source
     */
    public GapReconciliationService(GapRepositoryPort gapRepository, GapSourcePort gapSource, Clock timeSource) {
        this.gaps = gapRepository;
        this.source = gapSource;
        this.clock = timeSource;
    }

    /**
     * Checks late events against a sequence gap and appends the verdict. Re-sending the same batch
     * returns the first verdict without appending another one. The events of earlier batches are
     * read from the store, so the caller must have stored {@code lateEvents} before calling.
     *
     * @param gapId the UNEXPLAINED sequence gap
     * @param batchId batch that carried the late events
     * @param lateEvents client events of the session whose seqs lie inside the gap, in any order
     * @return the stored reconciliation
     * @throws IllegalArgumentException when the gap is unknown or not a sequence gap, or an event is
     *         empty, out of the range or from another session
     * @throws IllegalStateException when the gap is already reconciled
     */
    public GapReconciliation reconcile(UUID gapId, UUID batchId, List<ClientEventEnvelope> lateEvents) {
        AssessmentGap gap = gaps.findById(gapId)
                .filter(found -> found.kind() == GapKind.SEQ_GAP)
                .orElseThrow(() -> new IllegalArgumentException("No sequence gap " + gapId));
        List<GapReconciliation> previous = gaps.findReconciliations(gapId);
        for (GapReconciliation reconciliation : previous) {
            if (reconciliation.batchId().equals(batchId)) {
                return reconciliation;
            }
        }
        if (GapStatus.derive(previous.stream().map(GapReconciliation::outcome).toList()) == GapStatus.RECONCILED) {
            throw new IllegalStateException("Gap " + gapId + " is already reconciled");
        }
        List<ClientEventEnvelope> sorted = sortedInside(gap, lateEvents);
        SeqRange range = gap.seqRange();
        String hashBefore = hashBefore(gap);
        String prevHashAfter = source.clientEventLink(gap.sessionId(), range.to() + 1)
                .map(ChainLink::prevHash).orElse(null);
        ReconciliationOutcome outcome = GapFillVerifier.verify(range, sorted, hashBefore, prevHashAfter);
        if (outcome == ReconciliationOutcome.PARTIAL) {
            outcome = GapFillVerifier.verifyStored(range, source.clientLinks(gap.sessionId(), range),
                    hashBefore, prevHashAfter, previous.stream()
                            .anyMatch(earlier -> earlier.outcome() == ReconciliationOutcome.REJECTED_ALTERED));
        }
        SeqRange recovered = switch (outcome) {
            case RECOVERED -> range;
            case PARTIAL -> new SeqRange(sorted.get(0).seq(), sorted.get(sorted.size() - 1).seq());
            case REJECTED_ALTERED -> null;
        };
        return gaps.appendReconciliation(GapReconciliation.of(gapId, batchId, outcome, recovered, clock.instant()));
    }

    private static List<ClientEventEnvelope> sortedInside(AssessmentGap gap, List<ClientEventEnvelope> lateEvents) {
        if (lateEvents.isEmpty()) {
            throw new IllegalArgumentException("A fill needs at least one event");
        }
        for (ClientEventEnvelope event : lateEvents) {
            if (!event.sessionId().equals(gap.sessionId()) || !gap.seqRange().contains(event.seq())) {
                throw new IllegalArgumentException("Event seq " + event.seq() + " does not belong to the gap");
            }
        }
        return lateEvents.stream().sorted(Comparator.comparingLong(ClientEventEnvelope::seq)).toList();
    }

    private String hashBefore(AssessmentGap gap) {
        long from = gap.seqRange().from();
        if (from == FIRST_SEQ) {
            return AssessmentEventHasher.genesisHash();
        }
        return source.clientEventLink(gap.sessionId(), from - 1).map(ChainLink::hash).orElse(null);
    }
}
