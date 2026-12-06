package ar.edu.utn.frc.tup.p4.assessment.session.web.dto;

import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/**
 * Lifecycle status a paired desktop reads with its assessment session token. It
 * works while the workspace is still being prepared and after a terminal
 * technical abort, so the app can keep waiting cheaply or show the useful reason
 * instead of a generic logout. It never carries repository data or a credential.
 *
 * @param sessionId the session of the token
 * @param attemptId the attempt of the session
 * @param sessionState ACTIVE, ENDED, REVOKED or EXPIRED
 * @param connection ONLINE or OFFLINE while active
 * @param lastSignalAt last accepted signal while active
 * @param heartbeatIntervalSec heartbeat interval the app must use
 * @param tokenExpiresAt expiry of the current session credential
 * @param workspaceStatus PROVISIONING, READY or FAILED
 * @param workspaceReadyAt instant the workspace became READY
 * @param activationSupported this Practical understands the activation lifecycle
 * @param activationRequired the attempt opted into it
 * @param activationState PENDING, ACTIVE, ABORTED or NOT_REQUIRED
 * @param activatedAt instant of the applied activation
 * @param activationDeadline authoritative deadline applied at activation
 * @param deadline null while pending, the authoritative deadline once active
 * @param preparationDeadlineAt two-minute preparation limit while PROVISIONING
 * @param technicalDeadlineAt next technical instant bounding a pending attempt
 * @param absoluteDeadlineAt absolute availability cap sent at creation
 * @param technicalAbortedAt instant of a terminal technical abort
 * @param technicalAbortReason stable technical reason
 * @param cleanupState Practical repository cleanup phase
 * @param cleanupReason stable cleanup reason
 * @param closedAt instant the attempt closed
 * @param closeReason SUBMIT or EXPIRED
 * @param acceptingPendingActivityUntil end of the flush grace while it runs
 * @param acceptsLateDelivery true when the attempt stays open past its deadline for a late delivery (MARK_LATE)
 * @param deadlineUploadUntil end of the window in which an opted-in desktop may still deliver the commit it
 *        sealed at the deadline; absent when the attempt or the session does not qualify. It stays visible
 *        after the window ends and alongside the receipt, so a restarted client stays edit-locked
 * @param submission the persisted freeze of the attempt as the submit route reports it; absent while the
 *        attempt is not frozen. It is a receipt read from the attempt, never a promise of an upload
 */
@Schema(description = "Lifecycle status readable with the assessment session token")
@SuppressWarnings("PMD.CommentSize")
public record SessionLifecycleStatusResponse(@JsonProperty("session_id") UUID sessionId,
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("session_state") String sessionState,
        @JsonProperty("connection") String connection,
        @JsonProperty("last_signal_at") Instant lastSignalAt,
        @JsonProperty("heartbeat_interval_sec") int heartbeatIntervalSec,
        @JsonProperty("token_expires_at") Instant tokenExpiresAt,
        @JsonProperty("workspace_status") ProvisioningStatus workspaceStatus,
        @JsonProperty("workspace_ready_at") Instant workspaceReadyAt,
        @JsonProperty("activation_supported") boolean activationSupported,
        @JsonProperty("activation_required") boolean activationRequired,
        @JsonProperty("activation_state") String activationState,
        @JsonProperty("activated_at") Instant activatedAt,
        @JsonProperty("activation_deadline") Instant activationDeadline,
        @JsonProperty("deadline") Instant deadline,
        @JsonProperty("preparation_deadline_at") Instant preparationDeadlineAt,
        @JsonProperty("technical_deadline_at") Instant technicalDeadlineAt,
        @JsonProperty("absolute_deadline_at") Instant absoluteDeadlineAt,
        @JsonProperty("technical_aborted_at") Instant technicalAbortedAt,
        @JsonProperty("technical_abort_reason") String technicalAbortReason,
        @JsonProperty("cleanup_state") String cleanupState,
        @JsonProperty("cleanup_reason") String cleanupReason,
        @JsonProperty("closed_at") Instant closedAt,
        @JsonProperty("close_reason") String closeReason,
        @JsonProperty("accepting_pending_activity_until") Instant acceptingPendingActivityUntil,
        @JsonProperty("accepts_late_delivery") boolean acceptsLateDelivery,
        @JsonProperty("deadline_upload_until") @JsonInclude(JsonInclude.Include.NON_NULL) Instant deadlineUploadUntil,
        @JsonProperty("submission") @JsonInclude(JsonInclude.Include.NON_NULL)
        AssessmentSubmitResponse submission) {
}
