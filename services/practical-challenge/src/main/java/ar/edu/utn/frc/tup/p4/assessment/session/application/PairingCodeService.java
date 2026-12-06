package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.PairingCodeFormat;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingCodeInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingCodeIssueConflictException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeStore;

import lombok.extern.slf4j.Slf4j;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Clock;

/**
 * Issues the one-time pairing codes a student uses to open an attempt in the
 * desktop app (SES-001) and consumes them when the app exchanges one (SES-002).
 *
 * <p>Only the HMAC of a code is stored and the plain code is never logged.
 */
@Slf4j
@Service
@SuppressWarnings("PMD.CommentSize")
public class PairingCodeService {

    /** How many times issuing is tried when a unique value collides with another request. */
    private static final int MAX_TRIES = 3;

    /** One atomic try at issuing a code. */
    private final PairingCodeIssuer issuer;

    /** Pairing codes already issued. */
    private final PairingCodeStore codes;

    /** Time source. */
    private final Clock clock;

    /** Counters of the sessions. */
    private final SessionMetrics metrics;

    /**
     * Creates the service.
     * @param codeIssuer one atomic try at issuing a code
     * @param codeStore pairing codes already issued
     * @param timeSource time source
     * @param sessionMetrics counters of the sessions
     */
    public PairingCodeService(PairingCodeIssuer codeIssuer, PairingCodeStore codeStore, Clock timeSource,
            SessionMetrics sessionMetrics) {
        this.issuer = codeIssuer;
        this.codes = codeStore;
        this.clock = timeSource;
        this.metrics = sessionMetrics;
    }

    /**
     * Issues a pairing code for an attempt, replacing the one it had. The checks and
     * the insert are one transaction under the lock of the attempt (see
     * {@link PairingCodeIssuer}). A database unique violation can then only come from
     * two different attempts drawing the same code at the same instant, so the try is
     * repeated, which draws a new code; if it keeps failing the caller is told to retry.
     * @param attemptId the attempt to open in the app
     * @param callerId the student asking, as identified by the gateway
     * @return the code with its expiry and launch link
     * @throws PairingCodeIssueConflictException when concurrent requests kept colliding
     */
    public IssuedPairingCode issue(String attemptId, String callerId) {
        for (int attempt = 1; attempt <= MAX_TRIES; attempt++) {
            try {
                IssuedPairingCode issued = issuer.issueOnce(attemptId, callerId);
                metrics.codeIssued();
                return issued;
            } catch (DataIntegrityViolationException collision) {
                log.warn("Issuing a pairing code collided with a concurrent request (try {} of {})", attempt,
                        MAX_TRIES);
            }
        }
        throw new PairingCodeIssueConflictException();
    }

    /**
     * Exchanges a pairing code, which marks it as used. Unknown, malformed, used,
     * expired and replaced codes all get the same answer. Used by the exchange of
     * the public route (SES-002).
     * @param rawCode the code as the app sent it, with or without the dash
     * @return the attempt the code opens and the student it was issued to
     * @throws PairingCodeInvalidException when the code cannot be exchanged
     */
    public ConsumedPairingCode consume(String rawCode) {
        String code = PairingCodeFormat.normalize(rawCode).orElseThrow(PairingCodeInvalidException::new);
        return codes.consume(code, clock.instant())
                .map(consumed -> new ConsumedPairingCode(consumed.getAttemptId(), consumed.getStudentId()))
                .orElseThrow(PairingCodeInvalidException::new);
    }

    /**
     * Tells whether a code can still be exchanged, without exchanging it: the code is NOT
     * consumed. Used by the launch script routes, which only need to know that printing a
     * command is worthwhile. Malformed, unknown, used, expired and replaced codes all answer
     * false.
     * @param rawCode the code as the caller sent it, with or without the dash
     * @return true when an exchange of the code would succeed now
     */
    public boolean isLive(String rawCode) {
        return PairingCodeFormat.normalize(rawCode)
                .map(code -> codes.isLive(code, clock.instant()))
                .orElse(false);
    }
}
