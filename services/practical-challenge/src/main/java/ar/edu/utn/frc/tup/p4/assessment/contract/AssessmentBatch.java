package ar.edu.utn.frc.tup.p4.assessment.contract;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.UUID;

/**
 * Wire batch submitted by the telemetry agent under CON-202.
 *
 * @param batchId unique idempotency identifier for this batch
 * @param sessionId assessment session identifier
 * @param stream stream receiving these events
 * @param firstSeq first event sequence in the batch
 * @param lastSeq last event sequence in the batch
 * @param events ordered client events
 * @param treeHash optional workspace tree digest
 * @param prevReceiptHash hash of the previously acknowledged server receipt
 * @param clientSentAt time the client sent this batch
 * @param keyId identifier of the public key registered for this device
 * @param batchHash SHA-256 hash of the canonical batch hash inputs
 * @param signature Base64 Ed25519 signature over the raw batch-hash bytes
 */
@SuppressWarnings("PMD.CommentSize")
public record AssessmentBatch(
        @JsonProperty("batch_id") UUID batchId,
        @JsonProperty("session_id") UUID sessionId,
        AssessmentStream stream,
        @JsonProperty("first_seq") long firstSeq,
        @JsonProperty("last_seq") long lastSeq,
        List<ClientEventEnvelope> events,
        @JsonProperty("tree_hash") String treeHash,
        @JsonProperty("prev_receipt_hash") String prevReceiptHash,
        @JsonProperty("client_sent_at") String clientSentAt,
        @JsonProperty("key_id") String keyId,
        @JsonProperty("batch_hash") String batchHash,
        String signature
) {
}
