package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeCreateRequest;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/** Validates the Idempotency-Key of a challenge creation and fingerprints the request it came with. */
// PMD CommentSize choca con Checkstyle, que exige @param/@return: se documenta igual y se silencia solo esta regla.
@SuppressWarnings("PMD.CommentSize")
public final class ChallengeCreationIdempotency {
    /** Shortest accepted key. */
    private static final int MIN_LENGTH = 8;
    /** Longest accepted key; the column of the claim table holds the same amount. */
    private static final int MAX_LENGTH = 128;
    /** First visible ASCII character (the exclamation mark); below it are control characters and the space. */
    private static final int FIRST_VISIBLE = '!';
    /** Last visible ASCII character (the tilde). */
    private static final int LAST_VISIBLE = '~';

    private ChallengeCreationIdempotency() { }

    /** Rejects a key that is too short, too long or has characters outside visible ASCII.
     * @param key header value; absent means the client did not ask for idempotency
     */
    public static void validate(String key) {
        if (key == null) {
            return;
        }
        if (key.length() < MIN_LENGTH || key.length() > MAX_LENGTH
                || key.chars().anyMatch(character -> character < FIRST_VISIBLE || character > LAST_VISIBLE)) {
            throw ValidationException.invalidValue(
                    "Idempotency-Key must contain 8 to 128 visible ASCII characters", "Idempotency-Key", null);
        }
    }

    /**
     * Creates a stable digest of the request: surrounding whitespace and absent optional text do not
     * change it. Every field enters the digest after its own length, so no text, whatever characters it
     * holds, can be mistaken for the boundary between two fields. {@code auto_publish = false} adds one
     * more field; an absent or true value adds none, so digests stored before the field existed still match.
     * @param request creation values as the client sent them
     * @return lowercase hexadecimal SHA-256 of the canonical form
     */
    public static String fingerprint(ChallengeCreateRequest request) {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
        for (String field : fields(request)) {
            byte[] bytes = field.getBytes(StandardCharsets.UTF_8);
            digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
            digest.update(bytes);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static List<String> fields(ChallengeCreateRequest request) {
        List<String> fields = new ArrayList<>(List.of(normalize(request.title()), normalize(request.description()),
                normalize(request.type()), normalize(request.difficulty()), String.valueOf(request.retries()),
                String.valueOf(request.approvalThreshold()), Objects.toString(request.settings(), ""),
                normalize(request.courseCohortId())));
        if (!request.autoPublishOrDefault()) {
            fields.add("auto_publish=false");
        }
        // Solo cuando es true, para no cambiar la huella de las claves que ya existen.
        if (request.ideTutorialOrDefault()) {
            fields.add("ide_tutorial=true");
        }
        return fields;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim();
    }
}
