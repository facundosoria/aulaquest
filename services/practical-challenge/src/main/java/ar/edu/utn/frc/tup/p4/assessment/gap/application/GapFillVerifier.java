package ar.edu.utn.frc.tup.p4.assessment.gap.application;

import java.util.List;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventHasher;
import ar.edu.utn.frc.tup.p4.assessment.contract.ClientEventEnvelope;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.ReconciliationOutcome;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SeqRange;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.StoredLink;

/**
 * Pure hash-continuity check of late events offered for a sequence gap (ING-006, CON-002). A BREAK
 * is a hash mismatch between two present events (CON-108), so only links whose both ends are known
 * are checked; a fill is RECOVERED only when it covers the whole range and both ends of the range
 * are proven to link to the stored chain.
 */
@SuppressWarnings("PMD.CommentSize")
final class GapFillVerifier {

    private GapFillVerifier() {
    }

    /**
     * Verifies a fill.
     *
     * @param range the missing range
     * @param sortedFill late events inside the range, sorted by seq
     * @param hashBefore hash of the event at {@code range.from() - 1}, or null when it is unknown
     * @param prevHashAfter prev hash of the event at {@code range.to() + 1}, or null when it is unknown
     * @return the outcome of the check
     */
    static ReconciliationOutcome verify(SeqRange range, List<ClientEventEnvelope> sortedFill, String hashBefore,
            String prevHashAfter) {
        if (!intact(sortedFill)) {
            return ReconciliationOutcome.REJECTED_ALTERED;
        }
        ClientEventEnvelope first = sortedFill.get(0);
        ClientEventEnvelope last = sortedFill.get(sortedFill.size() - 1);
        boolean startsAtGap = first.seq() == range.from();
        boolean endsAtGap = last.seq() == range.to();
        if (startsAtGap && hashBefore != null && !hashBefore.equals(first.prevHash())
                || endsAtGap && prevHashAfter != null && !prevHashAfter.equals(last.hash())) {
            return ReconciliationOutcome.REJECTED_ALTERED;
        }
        boolean complete = sortedFill.size() == range.length();
        boolean anchored = hashBefore != null && prevHashAfter != null;
        return complete && anchored ? ReconciliationOutcome.RECOVERED : ReconciliationOutcome.PARTIAL;
    }

    /**
     * Verifies a gap against every event stored inside it, for a fill spread over several batches.
     * The payloads were checked when each batch arrived, so only the hash links are compared here.
     *
     * @param range the missing range
     * @param stored links of the stored events inside the range, ascending by seq
     * @param hashBefore hash of the event at {@code range.from() - 1}, or null when it is unknown
     * @param prevHashAfter prev hash of the event at {@code range.to() + 1}, or null when it is unknown
     * @param earlierAltered true when an earlier batch for this gap was rejected as altered; its
     *        events still occupy their seqs, so the range can never be recovered
     * @return RECOVERED when the stored events cover and link the whole range, REJECTED_ALTERED when
     *         two stored links do not match, otherwise PARTIAL
     */
    static ReconciliationOutcome verifyStored(SeqRange range, List<StoredLink> stored, String hashBefore,
            String prevHashAfter, boolean earlierAltered) {
        if (stored.isEmpty()) {
            return ReconciliationOutcome.PARTIAL;
        }
        StoredLink previous = null;
        for (StoredLink link : stored) {
            if (previous != null && link.seq() == previous.seq() + 1 && !link.prevHash().equals(previous.hash())) {
                return ReconciliationOutcome.REJECTED_ALTERED;
            }
            previous = link;
        }
        StoredLink first = stored.get(0);
        StoredLink last = stored.get(stored.size() - 1);
        boolean startsAtGap = first.seq() == range.from();
        boolean endsAtGap = last.seq() == range.to();
        if (startsAtGap && hashBefore != null && !hashBefore.equals(first.prevHash())
                || endsAtGap && prevHashAfter != null && !prevHashAfter.equals(last.hash())) {
            return ReconciliationOutcome.REJECTED_ALTERED;
        }
        boolean complete = stored.size() == range.length() && hashBefore != null && prevHashAfter != null;
        return complete && !earlierAltered ? ReconciliationOutcome.RECOVERED : ReconciliationOutcome.PARTIAL;
    }

    private static boolean intact(List<ClientEventEnvelope> sortedFill) {
        ClientEventEnvelope previous = null;
        for (ClientEventEnvelope event : sortedFill) {
            if (!selfConsistent(event) || previous != null && !linked(previous, event)) {
                return false;
            }
            previous = event;
        }
        return true;
    }

    private static boolean selfConsistent(ClientEventEnvelope event) {
        return event.payloadHash().equals(AssessmentEventHasher.payloadHash(event.payload()))
                && event.hash().equals(AssessmentEventHasher.eventHash(event));
    }

    private static boolean linked(ClientEventEnvelope previous, ClientEventEnvelope event) {
        if (event.seq() == previous.seq()) {
            return false;
        }
        return event.seq() != previous.seq() + 1 || event.prevHash().equals(previous.hash());
    }
}
