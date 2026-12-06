package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Receipt returned after append or an exact retry.
 *
 * @param batchId acknowledged CON-202 batch id
 * @param sessionId assessment session id
 * @param acceptedFirstSeq first accepted client sequence
 * @param acceptedLastSeq last accepted client sequence
 * @param nextExpectedSeq next expected client sequence
 * @param serverTs receipt timestamp assigned by the server
 * @param serverHash receipt-chain digest
 * @param verdicts accepted chain/gap verdicts
 * @param sessionState current session lifecycle state
 * @param heartbeatIntervalSec configured heartbeat interval
 * @param skewMs measured server/client clock skew
 */
@SuppressWarnings("PMD.CommentSize")
public record AssessmentBatchReceipt(
        UUID batchId,
        UUID sessionId,
        long acceptedFirstSeq,
        long acceptedLastSeq,
        long nextExpectedSeq,
        Instant serverTs,
        String serverHash,
        List<AssessmentReceiptVerdict> verdicts,
        String sessionState,
        int heartbeatIntervalSec,
        long skewMs
) {
}
