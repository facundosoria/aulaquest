package ar.edu.utn.frc.tup.p4.assessment.contract;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/** Validates CON-202 bounds and the ordered client event chain. */
public final class AssessmentBatchValidator {

    /** Nanoseconds in one millisecond for CON-004 timestamps. */
    private static final int NANOS_PER_MILLISECOND = 1_000_000;
    /** Lowercase SHA-256 wire digest. */
    private static final Pattern SHA256_PATTERN = Pattern.compile("^[0-9a-f]{64}$");

    private AssessmentBatchValidator() {
    }

    /**
     * Validates batch bounds and every event hash with the CON-204 defaults.
     *
     * @param batch batch to validate
     */
    public static void validate(AssessmentBatch batch) {
        validate(batch, AssessmentLimits.defaults());
    }

    /**
     * Validates batch bounds and every event hash before signature verification.
     *
     * @param batch batch to validate
     * @param limits configured size bounds
     */
    public static void validate(AssessmentBatch batch, AssessmentLimits limits) {
        Objects.requireNonNull(batch, "batch is required");
        Objects.requireNonNull(limits, "limits are required");
        Objects.requireNonNull(batch.batchId(), "batchId is required");
        Objects.requireNonNull(batch.sessionId(), "sessionId is required");
        requirePresent(batch.keyId(), "keyId");
        requirePresent(batch.signature(), "signature");
        validateTimestamp(batch.clientSentAt(), "clientSentAt");
        if (batch.stream() != AssessmentStream.CLIENT) {
            throw new IllegalArgumentException("Assessment batches must use the CLIENT stream");
        }

        List<ClientEventEnvelope> events = Objects.requireNonNull(batch.events(), "events are required");
        validateEventCount(events, limits);
        validateSequenceRange(batch, events);
        validateEventChain(batch, events, limits);
        requireSha256(batch.prevReceiptHash(), "prevReceiptHash");
        validateTreeHash(batch.treeHash());
    }

    private static void validateEventCount(List<ClientEventEnvelope> events, AssessmentLimits limits) {
        if (events.isEmpty() || events.size() > limits.maxEvents()) {
            throw new AssessmentBatchLimitException("Batch event count exceeds the CON-204 limit");
        }
    }

    private static void validateSequenceRange(AssessmentBatch batch, List<ClientEventEnvelope> events) {
        if (batch.firstSeq() < 1 || batch.lastSeq() < batch.firstSeq()) {
            throw new IllegalArgumentException("Batch sequence range is invalid");
        }
        ClientEventEnvelope firstEvent = events.get(0);
        ClientEventEnvelope lastEvent = events.get(events.size() - 1);
        if (firstEvent.seq() != batch.firstSeq() || lastEvent.seq() != batch.lastSeq()) {
            throw new IllegalArgumentException("Batch sequence range must match the first and last event");
        }
        if (batch.lastSeq() - batch.firstSeq() + 1 != events.size()) {
            throw new IllegalArgumentException("Batch range must contain exactly one sequence per event");
        }
    }

    private static void validateEventChain(AssessmentBatch batch, List<ClientEventEnvelope> events,
            AssessmentLimits limits) {
        String expectedPrevHash = events.get(0).prevHash();
        long expectedSeq = batch.firstSeq();
        for (ClientEventEnvelope event : events) {
            validateEventLink(batch, event, expectedSeq, expectedPrevHash, limits);
            expectedPrevHash = event.hash();
            expectedSeq++;
        }
    }

    private static void validateEventLink(AssessmentBatch batch, ClientEventEnvelope event,
            long expectedSeq, String expectedPrevHash, AssessmentLimits limits) {
        if (!batch.sessionId().equals(event.sessionId()) || event.stream() != batch.stream()) {
            throw new IllegalArgumentException("Batch events must match its session and stream");
        }
        if (event.seq() != expectedSeq) {
            throw new IllegalArgumentException("Batch event sequence must be contiguous");
        }
        if (!expectedPrevHash.equals(event.prevHash())) {
            throw new IllegalArgumentException("Batch event hash chain is discontinuous");
        }
        AssessmentClientEventCatalog.validate(event);
        if (JcsCanonicalizer.canonicalize(event.payload()).length > limits.maxEventBytes()) {
            throw new AssessmentBatchLimitException("Event payload exceeds the CON-204 byte limit");
        }
        String computedPayloadHash = AssessmentEventHasher.payloadHash(event.payload());
        if (!computedPayloadHash.equals(event.payloadHash())) {
            throw new IllegalArgumentException("Event payload hash does not match its payload");
        }
        String computedEventHash = AssessmentEventHasher.eventHash(event);
        if (!computedEventHash.equals(event.hash()) || !SHA256_PATTERN.matcher(event.hash()).matches()) {
            throw new IllegalArgumentException("Event hash does not match its envelope");
        }
    }

    private static void validateTreeHash(String treeHash) {
        if (treeHash != null) {
            requireSha256(treeHash, "treeHash");
        }
    }

    private static void validateTimestamp(String value, String field) {
        requirePresent(value, field);
        Instant parsed = Instant.parse(value);
        if (!value.endsWith("Z") || parsed.getNano() % NANOS_PER_MILLISECOND != 0) {
            throw new IllegalArgumentException(field + " must be UTC with millisecond precision");
        }
    }

    private static void requirePresent(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
    }

    private static void requireSha256(String value, String field) {
        if (value == null || !SHA256_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException(field + " must be a lowercase SHA-256 digest");
        }
    }
}
