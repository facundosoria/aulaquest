package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * Encodes and decodes the opaque timeline cursor (CON-502). The cursor carries the
 * total order position and a format version, and is base64url encoded so a client
 * cannot read or hand-craft the raw sequence. A cursor that cannot be decoded is
 * treated as absent (first page), never as an error.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class EvidenceCursorCodec {

    /** Current cursor format version; bump to rotate the shape. */
    private static final int VERSION = 1;

    /** JSON codec of the cursor payload. */
    private final JsonMapper json;

    /**
     * Creates the codec.
     * @param jsonMapper the shared JSON mapper
     */
    public EvidenceCursorCodec(JsonMapper jsonMapper) {
        this.json = jsonMapper;
    }

    /**
     * Encodes a position into an opaque cursor.
     * @param position the last scanned position
     * @return the base64url cursor
     */
    public String encode(CursorPosition position) {
        byte[] payload = json.writeValueAsBytes(new CursorPayload(VERSION, position.serverTs().toString(),
                position.seq(), position.stream(), position.eventId().toString()));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(payload);
    }

    /**
     * Decodes an opaque cursor.
     * @param cursor the cursor received, or null
     * @return the position, or null when there is no usable cursor
     */
    public CursorPosition decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            byte[] payload = Base64.getUrlDecoder().decode(cursor);
            JsonNode node = json.readTree(payload);
            if (node.path("v").asInt() != VERSION) {
                return null;
            }
            return new CursorPosition(Instant.parse(node.path("ts").asString()), node.path("seq").asLong(),
                    node.path("stream").asString(), UUID.fromString(node.path("eventId").asString()));
        } catch (RuntimeException malformedCursor) {
            return null;
        }
    }

    /**
     * The wire shape of a cursor. The version is inside the payload so the shape can
     * be rotated without breaking old clients.
     *
     * @param v the format version
     * @param ts the server timestamp, ISO-8601
     * @param seq the sequence
     * @param stream the stream
     * @param eventId the event
     */
    private record CursorPayload(int v, String ts, long seq, String stream, String eventId) {
    }
}
