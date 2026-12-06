package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewTokenInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewSessionStore;

import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Issues and validates the opaque token a desktop holds after exchanging a review code.
 *
 * <p>The token is 32 random bytes in URL-safe Base64. Only its SHA-256 is stored, so a leaked row
 * cannot be replayed. The token is bound to one review session and one attempt: a request that
 * names another session or attempt is refused even when the token itself is valid.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ReviewTokenService {

    /** Number of random bytes of a token. */
    private static final int TOKEN_BYTES = 32;

    /** Prefix of the HTTP authorization value. */
    private static final String BEARER = "Bearer ";

    /** Source of randomness. */
    private final SecureRandom random = new SecureRandom();

    /** Sessions and their token digests. */
    private final ReviewSessionStore sessions;

    /**
     * Creates the service.
     * @param sessionStore sessions and token digests
     */
    public ReviewTokenService(ReviewSessionStore sessionStore) {
        this.sessions = sessionStore;
    }

    /**
     * Issues a new token and returns it with the digest that is stored.
     * @return the value the desktop keeps and its digest
     */
    public IssuedToken issue() {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        return new IssuedToken(token, digest(token));
    }

    /**
     * Hashes a token for storage or lookup.
     * @param token the token value
     * @return the hex encoded SHA-256
     */
    public String digest(String token) {
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(sha256.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("SHA-256 is not available", missing);
        }
    }

    /**
     * Authenticates the authorization header of an archive request.
     * @param authorization the header value, possibly null
     * @param reviewId the session the path names
     * @return the session
     * @throws ReviewTokenInvalidException when the token is missing, unknown, expired or from another session
     */
    public ReviewSessionEntity authenticateForSession(String authorization, UUID reviewId) {
        ReviewSessionEntity session = authenticate(authorization);
        if (!session.getId().equals(reviewId)) {
            throw new ReviewTokenInvalidException();
        }
        return session;
    }

    /**
     * Authenticates the authorization header of an authoring request.
     * @param authorization the header value, possibly null
     * @param attemptId the attempt the path names
     * @return the session
     * @throws ReviewTokenInvalidException when the token is missing, unknown, expired or from another attempt
     */
    public ReviewSessionEntity authenticateForAttempt(String authorization, String attemptId) {
        ReviewSessionEntity session = authenticate(authorization);
        if (!session.getAttemptId().equals(attemptId)) {
            throw new ReviewTokenInvalidException();
        }
        return session;
    }

    private ReviewSessionEntity authenticate(String authorization) {
        if (authorization == null || !authorization.startsWith(BEARER)) {
            throw new ReviewTokenInvalidException();
        }
        String token = authorization.substring(BEARER.length()).trim();
        if (token.isEmpty()) {
            throw new ReviewTokenInvalidException();
        }
        return sessions.findByTokenHash(digest(token))
                .map(sessions::requireLiveToken)
                .orElseThrow(ReviewTokenInvalidException::new);
    }

    /**
     * A token and the digest that is stored for it.
     * @param value the token the desktop keeps
     * @param digest the SHA-256 stored in the session
     */
    public record IssuedToken(String value, String digest) {
    }
}
