package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionExpiredException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionTokenInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Renews a session token (SES-006). The app proves it still holds the device key by
 * signing the renewal, so a stolen token alone cannot be renewed.
 *
 * <p>The signed text is {@code "tpi-assessment-refresh\n" + sessionId + "\n" +
 * signedAt}, with {@code signedAt} exactly as sent, and the signature is Ed25519 in
 * base64. The signing time must be close to the server clock and later than the one of
 * the last renewal, so a captured request cannot be replayed. The new token never
 * outlives the deadline of the attempt plus the final grace, and renewing never extends
 * the attempt. The old token keeps working for the overlap and then stops.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.PreserveStackTrace"})
public class SessionTokenRefreshService {

    /** First line of what the app signs, so a renewal signature is good for nothing else. */
    public static final String SIGNED_PREFIX = "tpi-assessment-refresh\n";

    /** Sessions. */
    private final SessionStore sessions;

    /** Validates fresh device signatures. */
    private final DeviceSignedRequestVerifier signedRequests;

    /** Requests a platform assessment credential. */
    private final AssessmentAccessTokenIssuerPort accessTokens;

    /** Attempts of the students. */
    private final AttemptJpaRepository attempts;

    /** Deadline and close lookup ports for attempts. */
    private final ExchangePorts attemptPorts;

    /** Module configuration. */
    private final AssessmentProperties properties;

    /** Time source. */
    private final Clock clock;

    /**
     * Creates the service.
     * @param sessionStore sessions
     * @param signedRequestVerifier validates paired device signatures
     * @param accessTokenIssuer issues platform assessment credentials
     * @param attemptRepository attempts of the students
     * @param ports deadline and close lookup ports
     * @param assessmentProperties module configuration
     * @param timeSource time source
     */
    public SessionTokenRefreshService(SessionStore sessionStore, DeviceSignedRequestVerifier signedRequestVerifier,
            AssessmentAccessTokenIssuerPort accessTokenIssuer, AttemptJpaRepository attemptRepository,
            ExchangePorts ports, AssessmentProperties assessmentProperties, Clock timeSource) {
        this.sessions = sessionStore;
        this.signedRequests = signedRequestVerifier;
        this.accessTokens = accessTokenIssuer;
        this.attempts = attemptRepository;
        this.attemptPorts = ports;
        this.properties = assessmentProperties;
        this.clock = timeSource;
    }

    /**
     * Renews the token of a session using the paired device signature.
     * @param sessionId the session, taken from the checked token
     * @param signedAt the signing time exactly as the app sent it
     * @param signature the Ed25519 signature in base64
     * @return the new token and its expiry
     * @throws InvalidExchangeRequestException when a field is missing or {@code signedAt} is not an instant
     * @throws SignatureInvalidException when the signature, the signing time or its order is wrong
     */
    @Transactional
    public TokenRefreshResult refresh(UUID sessionId, String signedAt, String signature) {
        Instant signedInstant;
        AssessmentSessionEntity session = sessions.lockById(sessionId).orElseThrow(SessionTokenInvalidException::new);
        Instant now = clock.instant();
        if (!session.isActive()) {
            throw new SessionTokenInvalidException();
        }
        signedInstant = signedRequests.verify(session, signedAt, signature, SIGNED_PREFIX);
        Instant expiresAt = newExpiry(session, now);
        if (!now.isBefore(expiresAt)) {
            throw new SessionExpiredException();
        }
        AssessmentAccessToken issued = accessTokens.issue(session.getStudentId(), session.getAttemptId(), expiresAt);
        expiresAt = issued.expiresAt();
        session.recordCredentialRefresh(expiresAt, signedInstant);
        sessions.update(session);
        return new TokenRefreshResult(issued.accessToken(), expiresAt);
    }

    private Instant newExpiry(AssessmentSessionEntity session, Instant now) {
        AttemptEntity attempt = attempts.findById(session.getAttemptId()).orElseThrow(AttemptNotActiveException::new);
        Instant byTtl = now.plus(properties.session().tokenTtl());
        // The token lifetime is the only cap without a deadline; a session created
        // with a fixed cap keeps it even when the attempt reports no deadline.
        Instant byDeadline = attemptPorts.deadlines().closeAtOf(attempt)
                .map(deadline -> session.capToTotalDeadline(deadline, properties.session().flushGrace()))
                .orElseGet(() -> session.fixedDeadlineCapOr(byTtl, properties.session().flushGrace()));
        Instant byClose = attemptPorts.closes().closeOf(attempt)
                .map(close -> close.closedAt().plus(properties.session().flushGrace()))
                .filter(cap -> cap.isBefore(byDeadline))
                .orElse(byDeadline);
        // Whole second: Users signs it as the JWT exp and refuses a fraction; rounding down never passes the cap.
        return (byTtl.isBefore(byClose) ? byTtl : byClose).truncatedTo(ChronoUnit.SECONDS);
    }
}
