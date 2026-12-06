package ar.edu.utn.frc.tup.p4.services.attendance;

import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.HexFormat;

/**
 * Rotating QR token of a class: {@code HMAC-SHA256(secret, floor(epochSeconds / step))},
 * truncated and hex encoded. The server accepts the current and the previous window, so a
 * student that scans just before a rotation still gets in.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
public class QrTokenService {

    /** Bytes of the per-class secret. */
    public static final int SECRET_BYTES = 32;

    /** Bytes of the HMAC kept in the token. */
    private static final int TOKEN_BYTES = 8;

    /** Algorithm that signs the token. */
    private static final String HMAC = "HmacSHA256";

    /** Milliseconds in a second. */
    private static final long MILLIS_PER_SECOND = 1000L;

    /** Source of the per-class secrets. */
    private final SecureRandom random = new SecureRandom();

    /** Tells the current instant; tests move it. */
    private final Clock clock;

    /**
     * Creates the service. The window length is not set here: each cohort has its own.
     *
     * @param attendanceClock clock
     */
    public QrTokenService(Clock attendanceClock) {
        this.clock = attendanceClock;
    }

    /**
     * Generates the secret of a new QR class.
     *
     * @return random bytes
     */
    public byte[] newSecret() {
        byte[] secret = new byte[SECRET_BYTES];
        random.nextBytes(secret);
        return secret;
    }

    /**
     * Token that is valid right now for a window of the given length.
     *
     * @param secret secret of the class
     * @param step seconds of one window
     * @return the current token
     */
    public String currentToken(byte[] secret, int step) {
        return tokenFor(secret, currentWindow(step));
    }

    /**
     * Seconds left before the current token rotates, for a window of the given length.
     *
     * @param step seconds of one window
     * @return seconds, at least 1
     */
    public int secondsUntilRotation(int step) {
        long now = clock.millis();
        long windowEnd = (currentWindow(step) + 1) * step * MILLIS_PER_SECOND;
        return (int) Math.max(1, (windowEnd - now + MILLIS_PER_SECOND - 1) / MILLIS_PER_SECOND);
    }

    /**
     * Whether a token belongs to the current or the previous window of the given length.
     *
     * @param secret secret of the class
     * @param token token sent by the student
     * @param step seconds of one window
     * @return true when it is accepted
     */
    public boolean isValid(byte[] secret, String token, int step) {
        if (secret == null || token == null) {
            return false;
        }
        long window = currentWindow(step);
        return matches(token, tokenFor(secret, window)) | matches(token, tokenFor(secret, window - 1));
    }

    private long currentWindow(int step) {
        return Math.floorDiv(clock.millis() / MILLIS_PER_SECOND, step);
    }

    private String tokenFor(byte[] secret, long window) {
        try {
            Mac mac = Mac.getInstance(HMAC);
            mac.init(new SecretKeySpec(secret, HMAC));
            byte[] digest = mac.doFinal(ByteBuffer.allocate(Long.BYTES).putLong(window).array());
            return HexFormat.of().formatHex(digest, 0, TOKEN_BYTES);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("HMAC is not available", exception);
        }
    }

    private boolean matches(String given, String expected) {
        return MessageDigest.isEqual(given.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                expected.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
