package ar.edu.utn.frc.tup.p4.assessment.contract;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import tools.jackson.databind.JsonNode;

/**
 * Client-supplied event fields from CON-001. Server-owned timestamp and confidence are deliberately
 * absent; ingestion assigns those values after validating the client event.
 *
 * @param eventId producer-generated event identifier
 * @param sessionId assessment session identifier
 * @param stream client chain identifier
 * @param seq contiguous position in the client chain
 * @param clientTs producer timestamp in UTC with millisecond precision
 * @param type catalog event type
 * @param typeVersion payload schema version
 * @param payload typed event payload
 * @param payloadHash SHA-256 hash of canonical payload JSON
 * @param prevHash previous event hash in the client chain
 * @param hash chain hash for this event
 * @param source validated client producer
 */
@SuppressWarnings("PMD.CommentSize")
public record ClientEventEnvelope(
        @JsonProperty("event_id") UUID eventId,
        @JsonProperty("session_id") UUID sessionId,
        AssessmentStream stream,
        long seq,
        @JsonProperty("client_ts") String clientTs,
        String type,
        @JsonProperty("type_version") int typeVersion,
        JsonNode payload,
        @JsonProperty("payload_hash") String payloadHash,
        @JsonProperty("prev_hash") String prevHash,
        String hash,
        AssessmentEventSource source
) {
    /** First accepted sequence number in a stream. */
    private static final long MIN_SEQUENCE = 1L;
    /** Highest sequence that JavaScript can represent exactly as a JSON number. */
    private static final long MAX_SAFE_SEQUENCE = 9_007_199_254_740_991L;
    /** First payload schema version for an event type. */
    private static final int MIN_TYPE_VERSION = 1;
    /** Number of nanoseconds in one millisecond. */
    private static final int NANOS_PER_MILLISECOND = 1_000_000;

    /** Required ISO-8601 timestamp shape for client events. */
    private static final String UTC_MILLISECONDS_PATTERN =
            "^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z$";
    /** Lowercase SHA-256 hexadecimal representation. */
    private static final String SHA256_PATTERN = "^[0-9a-f]{64}$";

    /** Validates stable structural constraints without assigning client-controlled trust. */
    public ClientEventEnvelope {
        Objects.requireNonNull(eventId, "eventId is required");
        Objects.requireNonNull(sessionId, "sessionId is required");
        Objects.requireNonNull(stream, "stream is required");
        Objects.requireNonNull(clientTs, "clientTs is required");
        Objects.requireNonNull(type, "type is required");
        Objects.requireNonNull(payload, "payload is required");
        Objects.requireNonNull(source, "source is required");
        if (stream != AssessmentStream.CLIENT) {
            throw new IllegalArgumentException("Client events must belong to the CLIENT stream");
        }
        if (seq < MIN_SEQUENCE || seq > MAX_SAFE_SEQUENCE) {
            throw new IllegalArgumentException("seq must be positive and exactly representable in JavaScript");
        }
        if (type.isBlank()) {
            throw new IllegalArgumentException("type must not be blank");
        }
        if (typeVersion < MIN_TYPE_VERSION) {
            throw new IllegalArgumentException("typeVersion must be positive");
        }
        if (!clientTs.matches(UTC_MILLISECONDS_PATTERN)) {
            throw new IllegalArgumentException("clientTs must use UTC ISO-8601 with millisecond precision");
        }
        Instant parsedTimestamp = Instant.parse(clientTs);
        if (parsedTimestamp.getNano() % NANOS_PER_MILLISECOND != 0) {
            throw new IllegalArgumentException("clientTs must not exceed millisecond precision");
        }
        if (!payload.isObject()) {
            throw new IllegalArgumentException("payload must be a JSON object");
        }
        requireSha256(payloadHash, "payloadHash");
        requireSha256(prevHash, "prevHash");
        requireSha256(hash, "hash");
    }

    private static void requireSha256(String value, String field) {
        Objects.requireNonNull(value, field + " is required");
        if (!value.matches(SHA256_PATTERN)) {
            throw new IllegalArgumentException(field + " must be a lowercase SHA-256 digest");
        }
    }
}
