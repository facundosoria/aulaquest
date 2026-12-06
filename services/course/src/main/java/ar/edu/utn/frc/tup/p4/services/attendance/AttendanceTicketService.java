package ar.edu.utn.frc.tup.p4.services.attendance;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/**
 * Stateless ticket that keeps a scan alive while the student logs in. It carries the class, the
 * moment and the network of the scan plus a random nonce, and expires after ten minutes. It is signed with HMAC, so
 * nothing is stored on the server and a ticket made for one class is useless for another.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
public class AttendanceTicketService {

    /** Name of the cookie that carries the ticket. */
    public static final String COOKIE_NAME = "fu_att";

    /** Algorithm that signs the ticket. */
    private static final String HMAC = "HmacSHA256";

    /** Separates the parts of a ticket payload. */
    private static final String SEPARATOR = "|";

    /** Parts of a ticket payload: class, claimed at, claim ip, expires at, nonce. */
    private static final int PAYLOAD_PARTS = 5;

    /** Logs the configuration warnings. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttendanceTicketService.class);

    /** Position of the expiry in a ticket payload. */
    private static final int EXPIRES_AT_PART = 3;

    /** Position of the nonce in a ticket payload. */
    private static final int NONCE_PART = 4;

    /** Bytes of the random value that makes each ticket unique. */
    private static final int NONCE_BYTES = 16;

    /** Source of the ticket nonces. */
    private final SecureRandom nonceSource = new SecureRandom();

    /** Signing key. */
    private final byte[] key;

    /** Seconds a ticket lives. */
    private final long ticketTtlSeconds;

    /** Tells the current instant. */
    private final Clock clock;

    /** Checks the scanned token. */
    private final QrTokenService tokenService;

    /**
     * What a valid ticket says.
     *
     * @param classId class the student scanned
     * @param claimedAt moment of the scan
     * @param claimIp address that made the scan, may be empty
     * @param expiresAt moment the ticket stops working
     * @param nonce random value that makes the ticket unique, so it can register only one student
     */
    public record Ticket(UUID classId, Instant claimedAt, String claimIp, Instant expiresAt, String nonce) {
    }

    /**
     * Creates the service.
     *
     * @param secret signing key; when blank a random one is used, which only works for a single
     *               instance and loses the tickets on restart
     * @param ttl seconds a ticket lives
     * @param attendanceClock clock
     * @param tokens checks the scanned token
     */
    public AttendanceTicketService(@Value("${attendance.ticket.secret:}") String secret,
                                   @Value("${attendance.ticket.ttl-seconds:600}") long ttl,
                                   Clock attendanceClock, QrTokenService tokens) {
        if (secret == null || secret.isBlank()) {
            LOGGER.warn("attendance.ticket.secret is not set: using a random key for this instance only");
            byte[] random = new byte[QrTokenService.SECRET_BYTES];
            new SecureRandom().nextBytes(random);
            this.key = random;
        } else {
            this.key = secret.getBytes(StandardCharsets.UTF_8);
        }
        this.ticketTtlSeconds = ttl;
        this.clock = attendanceClock;
        this.tokenService = tokens;
    }

    /**
     * Seconds a ticket lives, for the cookie lifetime.
     *
     * @return the lifetime in seconds
     */
    public long ttlSeconds() {
        return ticketTtlSeconds;
    }

    /**
     * Issues a ticket when the scanned token is the current or the previous one of a window of the
     * given length.
     *
     * @param classId class that was scanned
     * @param secret secret of the class
     * @param token scanned token
     * @param claimIp address that scanned, may be null
     * @param stepSeconds seconds each QR code lives in the cohort
     * @return the ticket, or empty when the token is not accepted
     */
    public Optional<String> issueIfValid(UUID classId, byte[] secret, String token, String claimIp,
                                         int stepSeconds) {
        return tokenService.isValid(secret, token, stepSeconds)
                ? Optional.of(issue(classId, claimIp)) : Optional.empty();
    }

    /**
     * Issues a ticket for a scan.
     *
     * @param classId class that was scanned
     * @param claimIp address that scanned, may be null
     * @return the signed ticket value
     */
    public String issue(UUID classId, String claimIp) {
        Instant now = clock.instant();
        String payload = String.join(SEPARATOR, classId.toString(), Long.toString(now.getEpochSecond()),
                claimIp == null ? "" : claimIp, Long.toString(now.plusSeconds(ticketTtlSeconds).getEpochSecond()),
                newNonce());
        String encoded = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        return encoded + "." + sign(encoded);
    }

    /**
     * Checks a ticket: signature, shape and expiry.
     *
     * @param value value read from the cookie
     * @return the ticket, or empty when it is forged, malformed or expired
     */
    public Optional<Ticket> verify(String value) {
        if (value == null) {
            return Optional.empty();
        }
        int dot = value.indexOf('.');
        if (dot <= 0 || dot == value.length() - 1) {
            return Optional.empty();
        }
        String encoded = value.substring(0, dot);
        boolean authentic = MessageDigest.isEqual(sign(encoded).getBytes(StandardCharsets.UTF_8),
                value.substring(dot + 1).getBytes(StandardCharsets.UTF_8));
        if (!authentic) {
            return Optional.empty();
        }
        try {
            String payload = new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
            String[] parts = payload.split("\\|", -1);
            if (parts.length != PAYLOAD_PARTS) {
                return Optional.empty();
            }
            Ticket ticket = new Ticket(UUID.fromString(parts[0]),
                    Instant.ofEpochSecond(Long.parseLong(parts[1])), parts[2],
                    Instant.ofEpochSecond(Long.parseLong(parts[EXPIRES_AT_PART])), parts[NONCE_PART]);
            return clock.instant().isBefore(ticket.expiresAt()) ? Optional.of(ticket) : Optional.empty();
        } catch (IllegalArgumentException malformed) {
            return Optional.empty();
        }
    }

    private String newNonce() {
        byte[] bytes = new byte[NONCE_BYTES];
        nonceSource.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private String sign(String encodedPayload) {
        try {
            Mac mac = Mac.getInstance(HMAC);
            mac.init(new SecretKeySpec(key, HMAC));
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(encodedPayload.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("HMAC is not available", exception);
        }
    }
}
