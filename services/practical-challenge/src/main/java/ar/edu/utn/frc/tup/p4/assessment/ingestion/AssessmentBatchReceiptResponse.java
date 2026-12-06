package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/**
 * CON-203 HTTP representation with UTC millisecond timestamps.
 *
 * @param batchId acknowledged batch id
 * @param sessionId assessment session id
 * @param acceptedFirstSeq first accepted sequence
 * @param acceptedLastSeq last accepted sequence
 * @param nextExpectedSeq next expected sequence
 * @param serverTs server receipt time
 * @param serverHash receipt-chain hash
 * @param verdicts receipt verdicts
 * @param sessionState current session state
 * @param heartbeatIntervalSec heartbeat interval
 * @param skewMs client/server clock skew
 */
@SuppressWarnings("PMD.CommentSize")
public record AssessmentBatchReceiptResponse(
        @JsonProperty("batch_id") UUID batchId,
        @JsonProperty("session_id") UUID sessionId,
        @JsonProperty("accepted_first_seq") long acceptedFirstSeq,
        @JsonProperty("accepted_last_seq") long acceptedLastSeq,
        @JsonProperty("next_expected_seq") long nextExpectedSeq,
        @JsonProperty("server_ts") String serverTs,
        @JsonProperty("server_hash") String serverHash,
        List<AssessmentReceiptVerdict> verdicts,
        @JsonProperty("session_state") String sessionState,
        @JsonProperty("heartbeat_interval_sec") int heartbeatIntervalSec,
        @JsonProperty("skew_ms") long skewMs
) {
    /** Wire timestamp formatter required by CON-004. */
    private static final DateTimeFormatter UTC_MILLIS = DateTimeFormatter
            .ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS'Z'")
            .withZone(ZoneOffset.UTC);

    /**
     * Formats a timestamp exactly as it appears in the CON-203 wire receipt.
     * @param serverTs the instant
     * @return the CON-004 UTC timestamp with milliseconds
     */
    public static String formatServerTimestamp(Instant serverTs) {
        return UTC_MILLIS.format(serverTs);
    }

    /** Maps the application receipt to the CON-203 wire timestamps. */
    public static AssessmentBatchReceiptResponse from(AssessmentBatchReceipt receipt) {
        return new AssessmentBatchReceiptResponse(receipt.batchId(), receipt.sessionId(),
                receipt.acceptedFirstSeq(), receipt.acceptedLastSeq(), receipt.nextExpectedSeq(),
                formatServerTimestamp(receipt.serverTs()), receipt.serverHash(), receipt.verdicts(),
                receipt.sessionState(), receipt.heartbeatIntervalSec(), receipt.skewMs());
    }
}
