package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.InvalidExchangeRequestException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionExpiredException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionRevokedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Proves that a submit comes from the device of the attempt's current session (S3-HU16, gap G1 of
 * {@code assessment-session-guarantees.md}). The assessment JWT names only the attempt, so the
 * token filter resolves the submit to the latest session of the attempt; without this check the
 * device a new pairing replaced could still freeze the attempt while its token lives.
 *
 * <p>The app names its session and signs {@code "tpi-assessment-submit\n" + sessionId + "\n" +
 * signedAt} with its paired key. A session other than the current one is refused with the reason it
 * ended (a replaced device gets {@code session-revoked} with reason {@code SUPERSEDED}), and the
 * signature must verify with the current session's key, so naming the current session from another
 * device does not help either. Changing device stays possible: the new pairing becomes the current
 * session and its device signs.
 *
 * <p>The deadline upload of a sealed commit reuses this same session and device authority but is
 * domain-separated by its own text, which also binds the attempt and the commit so a submit proof or
 * another sha cannot be replayed as a claim (SES-019).
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class SubmitSignatureVerifier {

    /** Purpose prefix of the signed text of a submit. */
    public static final String SUBMIT_SIGNED_PREFIX = "tpi-assessment-submit\n";

    /** Purpose prefix of the signed text of a deadline upload. */
    public static final String DEADLINE_UPLOAD_SIGNED_PREFIX = "tpi-assessment-deadline-upload\n";

    /** Verifies the device signature. */
    private final DeviceSignedRequestVerifier signatures;

    /** Reads the session a refused request named, to answer why it ended. */
    private final SessionStore sessions;

    /**
     * Creates the verifier.
     * @param signedRequests verifies the device signature
     * @param sessionStore reads the session a refused request named
     */
    public SubmitSignatureVerifier(DeviceSignedRequestVerifier signedRequests, SessionStore sessionStore) {
        this.signatures = signedRequests;
        this.sessions = sessionStore;
    }

    /**
     * Requires the submit to be signed by the device of the current session of the attempt.
     * @param principal the current session of the attempt, as the token filter resolved it
     * @param sessionId the session the app names, as sent
     * @param signedAt the signing moment, exactly as sent
     * @param signature base64 Ed25519 signature
     * @throws InvalidExchangeRequestException when a field is missing or malformed
     * @throws SessionRevokedException when the named session was replaced, logged out or revoked
     * @throws SessionExpiredException when the named session ended or expired
     * @throws AssessmentAccessDeniedException when the named session is not one of this attempt
     * @throws ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SignatureInvalidException
     *         when the signature is stale or not made with the current session's key
     */
    public void verify(SessionPrincipal principal, String sessionId, String signedAt, String signature) {
        UUID named = parse(sessionId);
        if (!named.equals(principal.sessionId())) {
            throw refusalFor(named, principal.attemptId());
        }
        signatures.verifyFresh(principal.sessionId(), principal.devicePublicKey(), signedAt, signature,
                SUBMIT_SIGNED_PREFIX);
    }

    /**
     * Requires the deadline upload to be signed by the device of the current session of the attempt, over
     * {@code "tpi-assessment-deadline-upload\n" + attemptId + "\n" + sessionId + "\n" + commitSha + "\n" +
     * signedAt}. The proof binds the attempt and the sealed commit, so it cannot be a submit proof, a claim
     * for another attempt or a claim for another sha.
     * @param principal the current session of the attempt, as the token filter resolved it
     * @param attemptId the attempt of the path
     * @param sessionId the session the app names, as sent
     * @param commitSha the commit the desktop sealed
     * @param signedAt the signing moment, exactly as sent
     * @param signature base64 Ed25519 signature
     * @throws InvalidExchangeRequestException when a field is missing or malformed
     * @throws AssessmentAccessDeniedException when the named session is not one of this attempt, or the path
     *         names another attempt
     * @throws SessionRevokedException when the named session was replaced, logged out or revoked
     * @throws SessionExpiredException when the named session ended or expired
     * @throws ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SignatureInvalidException
     *         when the signature is stale or not made with the current session's key
     */
    public void verifyDeadlineUpload(SessionPrincipal principal, String attemptId, String sessionId,
            String commitSha, String signedAt, String signature) {
        UUID named = parse(sessionId);
        if (!named.equals(principal.sessionId())) {
            throw refusalFor(named, principal.attemptId());
        }
        if (!principal.attemptId().equals(attemptId)) {
            throw new AssessmentAccessDeniedException();
        }
        if (commitSha == null || commitSha.isBlank()) {
            throw new InvalidExchangeRequestException("commitSha is required", "commit_sha",
                    PracticalErrorCode.VALIDATION_REQUIRED);
        }
        signatures.verifyFreshText(principal.devicePublicKey(), signedAt, signature,
                DEADLINE_UPLOAD_SIGNED_PREFIX + attemptId + "\n" + named + "\n" + commitSha + "\n" + signedAt);
    }

    private RuntimeException refusalFor(UUID named, String attemptId) {
        AssessmentSessionEntity session = sessions.findById(named)
                .filter(found -> attemptId.equals(found.getAttemptId()))
                .orElse(null);
        if (session == null) {
            return new AssessmentAccessDeniedException();
        }
        if (session.getEndReason() != null && session.getEndReason().revokes()) {
            return new SessionRevokedException(session.getEndReason());
        }
        return new SessionExpiredException();
    }

    @SuppressWarnings("PMD.PreserveStackTrace")
    private static UUID parse(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            throw new InvalidExchangeRequestException("sessionId is required", "session_id",
                    PracticalErrorCode.VALIDATION_REQUIRED);
        }
        try {
            return UUID.fromString(sessionId.trim());
        } catch (IllegalArgumentException notUuid) {
            throw new InvalidExchangeRequestException("sessionId must be a UUID", "session_id",
                    PracticalErrorCode.VALIDATION_INVALID_FORMAT);
        }
    }
}
