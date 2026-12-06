package ar.edu.utn.frc.tup.p4.assessment.contract;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/** CON-002 payload and event hashing over RFC 8785 canonical UTF-8 bytes. */
public final class AssessmentEventHasher {

    /** CON-002 starting hash for a new evidence stream. */
    private static final String GENESIS_HASH = "0".repeat(64);

    private AssessmentEventHasher() {
    }

    /**
     * Hashes the canonical JSON representation of a payload using SHA-256.
     *
     * @param payload JSON payload to hash
     * @return lowercase SHA-256 digest
     */
    public static String payloadHash(JsonNode payload) {
        return sha256Canonical(payload);
    }

    /**
     * Hashes any canonicalizable JSON value using RFC 8785 and SHA-256.
     *
     * @param value JSON value to hash
     * @return lowercase SHA-256 digest of its canonical UTF-8 representation
     */
    public static String sha256Canonical(JsonNode value) {
        return sha256(JcsCanonicalizer.canonicalize(value));
    }

    /**
     * Hashes CON-002 fields except eventId and server-owned fields.
     *
     * @param event client event envelope to hash
     * @return lowercase SHA-256 digest
     */
    public static String eventHash(ClientEventEnvelope event) {
        Objects.requireNonNull(event, "event is required");
        EventHashFields fields = new EventHashFields(event.sessionId(), event.stream(), event.seq(),
                event.clientTs(), event.type(), event.typeVersion(), event.payloadHash(), event.prevHash(),
                event.source());
        return eventHash(fields);
    }

    private static String eventHash(EventHashFields fields) {
        ObjectNode event = JsonNodeFactory.instance.objectNode();
        event.put("sessionId", fields.sessionId().toString());
        event.put("stream", fields.stream().name());
        event.put("seq", fields.seq());
        event.put("clientTs", fields.clientTs());
        event.put("type", fields.type());
        event.put("typeVersion", fields.typeVersion());
        event.put("payloadHash", fields.payloadHash());
        event.put("prevHash", fields.prevHash());
        event.put("source", fields.source().name());
        return sha256(JcsCanonicalizer.canonicalize(event));
    }

    /**
     * Returns the CON-002 genesis hash for a new stream.
     *
     * @return lowercase hexadecimal representation of 32 zero bytes
     */
    public static String genesisHash() {
        return GENESIS_HASH;
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime", exception);
        }
    }

    @SuppressWarnings("PMD.CommentRequired")
    private record EventHashFields(
            UUID sessionId,
            AssessmentStream stream,
            long seq,
            String clientTs,
            String type,
            int typeVersion,
            String payloadHash,
            String prevHash,
            AssessmentEventSource source
    ) {
    }
}
