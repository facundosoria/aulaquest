package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeHasher;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

/**
 * Short signed ticket that proves the teacher's session asked for a review code.
 *
 * <p>The code alone is not enough to exchange: the web issues the code from the authenticated
 * teacher session and hands a ticket signed with the platform pepper, bound to the attempt, the
 * teacher and the code. A leaked code without its ticket cannot start a review, and a ticket
 * cannot be minted without a teacher session.</p>
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidLiteralsInIfCondition"})
public class ReviewTicketService {

    /** Header the desktop sends the ticket in. */
    public static final String TICKET_HEADER = "X-Review-Ticket";

    /** Field separator of the signed payload; none of the fields can contain it. */
    private static final String SEPARATOR = "|";

    /** Number of fields of the signed payload. */
    private static final int PAYLOAD_FIELDS = 4;

    /** Position of the expiry inside the payload and of the code hash. */
    private static final int EXPIRY_INDEX = 3;

    /** Separator between the payload and its signature. */
    private static final char SIGNATURE = '.';

    /** Base64 URL encoder without padding: the ticket travels in a link and a header. */
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

    /** Base64 URL decoder. */
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    /** Signer of the ticket: the same HMAC the review codes use. */
    private final PairingCodeHasher signer;

    /** Time source. */
    private final Clock clock;

    /** How long a ticket is accepted after it is issued. */
    private final Duration ttl;

    /**
     * Creates the service.
     * @param ticketSigner quiet HMAC signer
     * @param timeSource time source
     * @param ticketTtl ticket lifetime
     */
    public ReviewTicketService(PairingCodeHasher ticketSigner, Clock timeSource,
            @Value("${app.assessment.review.ticket-ttl:PT15M}") Duration ticketTtl) {
        this.signer = ticketSigner;
        this.clock = timeSource;
        this.ttl = ticketTtl;
    }

    /**
     * Signs a ticket for one issued code.
     * @param attemptId the attempt under review
     * @param teacherId the teacher who issued the code
     * @param codeHash the HMAC of the code, as stored with the session
     * @return the ticket, {@code payload.signature}
     */
    public String issue(String attemptId, String teacherId, String codeHash) {
        long expiresAt = clock.instant().plus(ttl).getEpochSecond();
        String payload = String.join(SEPARATOR, attemptId, teacherId, codeHash, String.valueOf(expiresAt));
        return encode(payload) + SIGNATURE + signer.hash(payload);
    }

    /**
     * Tells whether a ticket is ours, is not expired and names exactly this session.
     * @param ticket the ticket the desktop sent, possibly null
     * @param attemptId the attempt of the session found by the code
     * @param teacherId the teacher of the session found by the code
     * @param codeHash the code hash of the session
     * @return true only when every field matches and the signature is valid
     */
    public boolean matches(String ticket, String attemptId, String teacherId, String codeHash) {
        if (ticket == null || ticket.isBlank()) {
            return false;
        }
        int separator = ticket.lastIndexOf(SIGNATURE);
        if (separator <= 0 || separator == ticket.length() - 1) {
            return false;
        }
        String encoded = ticket.substring(0, separator);
        String signature = ticket.substring(separator + 1);
        String payload;
        try {
            payload = new String(DECODER.decode(encoded), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException malformed) {
            return false;
        }
        if (!MessageDigest.isEqual(signer.hash(payload).getBytes(StandardCharsets.UTF_8),
                signature.getBytes(StandardCharsets.UTF_8))) {
            return false;
        }
        String[] fields = payload.split("\\|", -1);
        if (fields.length != PAYLOAD_FIELDS) {
            return false;
        }
        try {
            Instant expiresAt = Instant.ofEpochSecond(Long.parseLong(fields[EXPIRY_INDEX]));
            return expiresAt.isAfter(clock.instant())
                    && fields[0].equals(attemptId)
                    && fields[1].equals(teacherId)
                    && fields[2].equals(codeHash);
        } catch (NumberFormatException notATime) {
            return false;
        }
    }

    private static String encode(String payload) {
        return ENCODER.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
    }
}
