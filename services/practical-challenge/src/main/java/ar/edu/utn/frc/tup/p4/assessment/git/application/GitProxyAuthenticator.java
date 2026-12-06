package ar.edu.utn.frc.tup.p4.assessment.git.application;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitDeviceProof;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyException;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyFailure;
import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineUploadClaimService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineUploadClaimService.DeadlineUploadClaim;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.ConsumedSignatureChallenge;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SignatureChallengePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionExpiredException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionRevokedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Authenticates a Git request (GIT-002, GIT-015, GIT-018). It combines the session
 * gateway-validated attempt identity with the single-use device proof, and it fails closed:
 * a missing, unknown, expired, replayed or wrongly signed proof is refused before
 * any byte reaches upstream. The attempt is taken from the session, never from the
 * request, so a caller cannot reach another attempt.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.PreserveStackTrace", "PMD.ReturnEmptyCollectionRatherThanNull"})
public class GitProxyAuthenticator {

    /** Looks up the active attempt session. */
    private final SessionStore sessions;

    /** Decides whether the session may operate. */
    private final SessionAccessPolicy policy;

    /** Verifies the device proof challenges. */
    private final SignatureChallengePort challenges;

    /** Validates the reserved deadline upload. */
    private final DeadlineUploadClaimService uploads;

    /**
     * Creates the authenticator.
     * @param sessionStore looks up active sessions by attempt
     * @param accessPolicy decides whether the session may operate
     * @param challengePort verifies the device proof challenges
     * @param deadlineUploads validates the reserved deadline upload
     */
    public GitProxyAuthenticator(SessionStore sessionStore, SessionAccessPolicy accessPolicy,
            SignatureChallengePort challengePort, DeadlineUploadClaimService deadlineUploads) {
        this.sessions = sessionStore;
        this.policy = accessPolicy;
        this.challenges = challengePort;
        this.uploads = deadlineUploads;
    }

    /**
     * Authenticates a Git request. Only receive endpoints can supply an upload id.
     * @param attempt the raw credential of the request
     * @param uploadId the deadline upload id on a receive request, otherwise null
     * @return the session and optional authorized reservation
     */
    public AuthenticatedGit authenticate(GitAuthAttempt attempt, UUID uploadId) {
        AssessmentSessionEntity session = sessionOf(attempt);
        verifyDeviceProof(attempt, session);
        if (uploadId == null) {
            authorize(session, SessionScope.GIT, attempt.now());
            return new AuthenticatedGit(session, null);
        }
        if (!attempt.scopes().contains(SessionScope.SUBMIT) || !session.scopeSet().contains(SessionScope.GIT)) {
            throw new GitProxyException(GitProxyFailure.ACCESS_DENIED);
        }
        authorize(session, SessionScope.SUBMIT, attempt.now());
        DeadlineUploadClaim upload = uploads.findAuthorizedUpload(session.getAttemptId(), session.getId(),
                uploadId, attempt.now()).orElseThrow(() -> new GitProxyException(GitProxyFailure.ACCESS_DENIED));
        return new AuthenticatedGit(session, upload);
    }

    /**
     * The session authenticated by the device proof, with a reservation only for a deadline receive.
     * @param session the authenticated session
     * @param upload the authorized reservation, or null for ordinary Git
     */
    public record AuthenticatedGit(AssessmentSessionEntity session, DeadlineUploadClaim upload) {
    }

    private AssessmentSessionEntity sessionOf(GitAuthAttempt attempt) {
        if (attempt.attemptId() == null || attempt.attemptId().isBlank()) {
            throw new GitProxyException(GitProxyFailure.AUTHENTICATION_REQUIRED,
                    "The Git request needs gateway-validated attempt identity");
        }
        AssessmentSessionEntity session = sessions.activeOf(attempt.attemptId())
                .orElseThrow(() -> new GitProxyException(GitProxyFailure.SESSION_TOKEN_INVALID,
                        "The assessment session is not active"));
        if (!session.getId().equals(attempt.pathSessionId())) {
            throw new GitProxyException(GitProxyFailure.ACCESS_DENIED,
                    "The session of the token does not match the requested one");
        }
        if (!session.getAttemptId().equals(attempt.attemptId()) || attempt.scopes() == null
                || !attempt.scopes().contains(SessionScope.GIT)) {
            throw new GitProxyException(GitProxyFailure.ACCESS_DENIED,
                    "The gateway attempt identity or scopes do not authorize this Git request");
        }
        return session;
    }

    private void verifyDeviceProof(GitAuthAttempt attempt, AssessmentSessionEntity session) {
        if (isBlank(attempt.challengeId()) || isBlank(attempt.installId()) || isBlank(attempt.deviceProof())) {
            throw deviceProofInvalid();
        }
        Optional<ConsumedSignatureChallenge> consumed = challenges.consume(attempt.challengeId(), attempt.now());
        if (consumed.isEmpty() || !matches(consumed.get(), session, attempt.installId())
                || !GitDeviceProof.verify(session.getDevicePublicKey(), consumed.get().challenge(),
                        attempt.deviceProof())) {
            throw deviceProofInvalid();
        }
    }

    private static boolean matches(ConsumedSignatureChallenge challenge, AssessmentSessionEntity session,
            String installId) {
        return session.getId().toString().equals(challenge.sessionId())
                && session.getAttemptId().equals(challenge.attemptId())
                && session.getInstallId().toString().equals(installId);
    }

    private void authorize(AssessmentSessionEntity session, SessionScope scope, Instant now) {
        try {
            policy.authorize(session, scope, now);
        } catch (SessionRevokedException revoked) {
            throw new GitProxyException(GitProxyFailure.SESSION_REVOKED, "The session was revoked");
        } catch (SessionExpiredException expired) {
            throw new GitProxyException(GitProxyFailure.SESSION_EXPIRED, "The session token expired");
        } catch (AssessmentAccessDeniedException denied) {
            throw new GitProxyException(GitProxyFailure.ACCESS_DENIED, "The session cannot use Git");
        } catch (SessionNotActiveException notActive) {
            throw new GitProxyException(GitProxyFailure.SESSION_NOT_ACTIVE, "The session is not active");
        } catch (AttemptNotActiveException attemptNotActive) {
            throw new GitProxyException(GitProxyFailure.ATTEMPT_NOT_ACTIVE, "The attempt is not in progress");
        }
    }

    private static GitProxyException deviceProofInvalid() {
        return new GitProxyException(GitProxyFailure.DEVICE_PROOF_INVALID, "The device proof is not valid");
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
