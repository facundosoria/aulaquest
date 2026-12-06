package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.GitRemote;
import ar.edu.utn.frc.tup.p4.assistant.application.AiBudget;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * The session an exchange opened (CON-205). The Users JWT appears only here and in the
 * response: it is never stored, and {@code toString} hides it so it cannot reach a log
 * by accident.
 *
 * @param sessionId the new session
 * @param sessionToken the Users-issued assessment JWT, returned once
 * @param expiresAt moment the JWT expires
 * @param attemptId the attempt the session belongs to
 * @param attemptDeadline moment the attempt ends, which is not the token expiry
 * @param keyId identifier of the device key
 * @param devicePublicKey canonical SPKI DER key for the device
 * @param authorLogin login selected for attempt author identity
 * @param authorEmail email selected for attempt author identity
 * @param heartbeatIntervalSec heartbeat interval the app must use, in seconds
 * @param repo the Git proxy remote of the session
 * @param stack the stack of the challenge, delivered unchanged
 * @param aiPolicy the AI policy of the challenge
 * @param limits the limits the app must respect
 * @param exerciseKind {@code WORKSPACE} for the usual attempts, {@code SQL} for an SQL answer kept in Git
 * @param answerPath the repository path of the SQL answer, null for any other attempt
 * @param activationSupported this Practical understands the activation lifecycle
 * @param activationRequired the attempt opted into the activation lifecycle
 * @param activationState PENDING, ACTIVE or NOT_REQUIRED
 * @param activatedAt instant of the applied activation, null while pending
 * @param attemptMode {@code PRACTICE} or {@code ASSESSMENT}, frozen in the attempt
 * @param assistantRequiresStudentKey whether the assistant of the attempt only answers with the student key
 * @param aiBudget what the attempt has used of its assistant usage budget, null when it has none
 * @param ideTutorial true only when the challenge is the IDE tutorial; null otherwise, so the wire omits it
 */
@SuppressWarnings("PMD.CommentSize")
public record SessionExchangeResult(UUID sessionId, String sessionToken, Instant expiresAt,
        String attemptId, Instant attemptDeadline, String keyId, String devicePublicKey,
        int heartbeatIntervalSec, GitRemote repo, String authorLogin, String authorEmail,
        Map<String, Object> stack, String aiPolicy,
        SessionLimits limits, String exerciseKind, String answerPath,
        boolean activationSupported, boolean activationRequired, String activationState, Instant activatedAt,
        String attemptMode, boolean assistantRequiresStudentKey, AiBudget aiBudget, Boolean ideTutorial) {

    /** Exercise kind of the attempts that are solved in a workspace. */
    public static final String KIND_WORKSPACE = "WORKSPACE";

    /** Exercise kind of an SQL attempt whose answer is a file of the student repository. */
    public static final String KIND_SQL = "SQL";

    /**
     * Builds the result of an attempt without usage budget.
     * @param sessionId the new session
     * @param sessionToken the assessment JWT
     * @param expiresAt moment the token stops working
     * @param attemptId the attempt
     * @param attemptDeadline moment the attempt ends
     * @param keyId device key id
     * @param devicePublicKey device public key
     * @param heartbeatIntervalSec heartbeat interval in seconds
     * @param repo the Git remote
     * @param authorLogin author login
     * @param authorEmail author email
     * @param stack the stack
     * @param aiPolicy the AI policy
     * @param limits session limits
     * @param exerciseKind exercise kind
     * @param answerPath SQL answer path
     * @param activationSupported whether activation is supported
     * @param activationRequired whether activation is required
     * @param activationState activation state
     * @param activatedAt activation instant
     * @param attemptMode attempt mode
     * @param assistantRequiresStudentKey whether the assistant needs the student key
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public SessionExchangeResult(UUID sessionId, String sessionToken, Instant expiresAt, String attemptId,
            Instant attemptDeadline, String keyId, String devicePublicKey, int heartbeatIntervalSec, GitRemote repo,
            String authorLogin, String authorEmail, Map<String, Object> stack, String aiPolicy,
            SessionLimits limits, String exerciseKind, String answerPath, boolean activationSupported,
            boolean activationRequired, String activationState, Instant activatedAt, String attemptMode,
            boolean assistantRequiresStudentKey) {
        this(sessionId, sessionToken, expiresAt, attemptId, attemptDeadline, keyId, devicePublicKey,
                heartbeatIntervalSec, repo, authorLogin, authorEmail, stack, aiPolicy, limits, exerciseKind,
                answerPath, activationSupported, activationRequired, activationState, activatedAt, attemptMode,
                assistantRequiresStudentKey, null, null);
    }

    @Override
    public String toString() {
        return "SessionExchangeResult[sessionId=" + sessionId + ", expiresAt=" + expiresAt + "]";
    }
}
