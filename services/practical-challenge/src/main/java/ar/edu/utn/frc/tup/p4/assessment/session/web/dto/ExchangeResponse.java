package ar.edu.utn.frc.tup.p4.assessment.session.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionExchangeResult;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionLimits;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.GitRemote;
import ar.edu.utn.frc.tup.p4.assistant.application.AiBudget;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * The session an exchange opened (CON-205). {@code toString} hides the token so it
 * cannot reach a log by accident.
 *
 * @param sessionId the new session
 * @param sessionToken Users-issued assessment JWT, returned as the existing wire member
 * @param expiresAt moment the token stops working
 * @param attemptId the attempt the session belongs to
 * @param attemptDeadline moment the attempt ends; {@code expiresAt} is only the token expiry
 * @param keyId identifier of the device key
 * @param devicePublicKey canonical Ed25519 SPKI DER of the paired device
 * @param heartbeatIntervalSec heartbeat interval the app must use, in seconds
 * @param repo the Git proxy remote of the session
 * @param stack the stack of the challenge, delivered unchanged
 * @param aiPolicy the effective AI policy of the attempt ({@code NONE}, {@code SOCRATIC_TUTOR},
 *        {@code ASSISTED} or {@code AGENT}); an unknown value must be treated as {@code NONE} by the client
 * @param limits the limits the app must respect
 * @param exerciseKind how the app must open the attempt: {@code WORKSPACE} or {@code SQL}
 * @param answerPath repository path of the SQL answer; absent unless the kind is {@code SQL}
 * @param activationSupported whether the peer supports the activation lifecycle
 * @param activationRequired whether the attempt must be activated before the data plane opens
 * @param activationState activation state of the attempt
 * @param activatedAt instant the activation was applied
 * @param attemptMode {@code PRACTICE} or {@code ASSESSMENT}; an unknown value must be treated as {@code PRACTICE}
 * @param assistantRequiresStudentKey whether the assistant of this attempt only answers with the student key
 *        (course mode STUDENT_ONLY, practice, ASSISTED or AGENT); always present
 * @param ideTutorial true only for the IDE tutorial; absent otherwise (the desktop ignores an unknown key)
 * @param aiBudget what the attempt has used of its assistant usage budget, so a resumed session can show the
 *        counters before the first step; absent when the attempt has no budget
 */
@Schema(description = "Session opened by the exchange")
@SuppressWarnings("PMD.CommentSize")
public record ExchangeResponse(@JsonProperty("session_id") UUID sessionId,
        @JsonProperty("session_token") String sessionToken,
        @JsonProperty("expires_at") Instant expiresAt,
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("attempt_deadline") Instant attemptDeadline,
        @JsonProperty("key_id") String keyId,
        @JsonProperty("device_public_key") String devicePublicKey,
        @JsonProperty("heartbeat_interval_sec") int heartbeatIntervalSec,
        Repo repo, Map<String, Object> stack,
        @JsonProperty("ai_policy") @Schema(description = "AI policy of the session",
                allowableValues = {"NONE", "SOCRATIC_TUTOR", "ASSISTED", "AGENT"}) String aiPolicy, Limits limits,
        @JsonProperty("exercise_kind") @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "How the app opens the attempt",
                allowableValues = {"WORKSPACE", "SQL"}) String exerciseKind,
        @JsonProperty("answer_path") @JsonInclude(JsonInclude.Include.NON_NULL) String answerPath,
        @JsonProperty("activation_supported") boolean activationSupported,
        @JsonProperty("activation_required") boolean activationRequired,
        @JsonProperty("activation_state") String activationState,
        @JsonProperty("activated_at") Instant activatedAt,
        @JsonProperty("attempt_mode") @Schema(description = "Mode of the attempt",
                allowableValues = {"PRACTICE", "ASSESSMENT"}) String attemptMode,
        @JsonProperty("assistant_requires_student_key") boolean assistantRequiresStudentKey,
        @JsonProperty("ai_budget") @JsonInclude(JsonInclude.Include.NON_NULL) AiBudget aiBudget,
        @JsonProperty("ide_tutorial") @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(
                description = "True only for the IDE tutorial: the desktop opens its wizard mode") Boolean ideTutorial) {

    /**
     * Builds a response of an attempt without usage budget.
     * @param sessionId the new session
     * @param sessionToken Users-issued assessment JWT
     * @param expiresAt moment the token stops working
     * @param attemptId the attempt the session belongs to
     * @param attemptDeadline moment the attempt ends
     * @param keyId identifier of the device key
     * @param devicePublicKey canonical Ed25519 SPKI DER of the paired device
     * @param heartbeatIntervalSec heartbeat interval in seconds
     * @param repo the Git proxy remote of the session
     * @param stack the stack of the challenge
     * @param aiPolicy the effective AI policy
     * @param limits the limits the app must respect
     * @param exerciseKind how the app must open the attempt
     * @param answerPath repository path of the SQL answer
     * @param activationSupported whether the peer supports the activation lifecycle
     * @param activationRequired whether the attempt must be activated
     * @param activationState activation state of the attempt
     * @param activatedAt instant the activation was applied
     * @param attemptMode PRACTICE or ASSESSMENT
     * @param assistantRequiresStudentKey whether the assistant only answers with the student key
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public ExchangeResponse(UUID sessionId, String sessionToken, Instant expiresAt, String attemptId,
            Instant attemptDeadline, String keyId, String devicePublicKey, int heartbeatIntervalSec, Repo repo,
            Map<String, Object> stack, String aiPolicy, Limits limits, String exerciseKind, String answerPath,
            boolean activationSupported, boolean activationRequired, String activationState, Instant activatedAt,
            String attemptMode, boolean assistantRequiresStudentKey) {
        this(sessionId, sessionToken, expiresAt, attemptId, attemptDeadline, keyId, devicePublicKey,
                heartbeatIntervalSec, repo, stack, aiPolicy, limits, exerciseKind, answerPath, activationSupported,
                activationRequired, activationState, activatedAt, attemptMode, assistantRequiresStudentKey, null, null);
    }

    /**
     * Gives the response for the session an exchange opened.
     * @param result what the exchange produced
     * @return the response
     */
    public static ExchangeResponse from(SessionExchangeResult result) {
        return new ExchangeResponse(result.sessionId(), result.sessionToken(), result.expiresAt(),
                result.attemptId(), result.attemptDeadline(), result.keyId(), result.devicePublicKey(),
                result.heartbeatIntervalSec(), Repo.from(result.repo(), result.authorLogin(), result.authorEmail()),
                result.stack(), result.aiPolicy(),
                Limits.from(result.limits()), result.exerciseKind(), result.answerPath(),
                result.activationSupported(), result.activationRequired(), result.activationState(),
                result.activatedAt(), result.attemptMode(), result.assistantRequiresStudentKey(),
                result.aiBudget(), result.ideTutorial());
    }

    @Override
    public String toString() {
        return "ExchangeResponse[sessionId=" + sessionId + ", expiresAt=" + expiresAt + "]";
    }

    /**
     * The Git remote and author identity of the session. The URL is the proxy,
     * never GitHub; author values are the verified identity snapshot on the attempt.
     *
     * @param url the proxy URL
     * @param branch the branch the app works on
     * @param authorLogin the GitHub login
     * @param authorEmail the GitHub email
     */
    public record Repo(String url, String branch, @JsonProperty("author_login") String authorLogin,
            @JsonProperty("author_email") String authorEmail) {

        static Repo from(GitRemote remote, String authorLogin, String authorEmail) {
            return new Repo(remote.url(), remote.branch(), authorLogin, authorEmail);
        }
    }

    /**
     * Limits the app must respect.
     *
     * @param maxBatchBytes largest accepted batch, in bytes
     * @param maxEventsPerBatch most events in a batch
     * @param maxPayloadBytes largest payload of one event, in bytes
     * @param flushGraceSec seconds after a freeze during which the app may still flush
     */
    @SuppressWarnings("PMD.CommentSize")
    public record Limits(@JsonProperty("max_batch_bytes") long maxBatchBytes,
            @JsonProperty("max_events_per_batch") int maxEventsPerBatch,
            @JsonProperty("max_payload_bytes") long maxPayloadBytes,
            @JsonProperty("flush_grace_sec") long flushGraceSec) {

        static Limits from(SessionLimits limits) {
            return new Limits(limits.maxBatchBytes(), limits.maxEventsPerBatch(), limits.maxPayloadBytes(),
                    limits.flushGraceSec());
        }
    }
}
