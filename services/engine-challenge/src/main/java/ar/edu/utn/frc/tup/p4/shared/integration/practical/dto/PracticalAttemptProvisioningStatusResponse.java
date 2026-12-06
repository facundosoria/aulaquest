package ar.edu.utn.frc.tup.p4.shared.integration.practical.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/** Tema 05's workspace confirmation and activation state for an attempt.
 * @param attemptId remote attempt identifier
 * @param studentId remote attempt owner
 * @param courseId Tema 05's own course identifier, not the catalog UUID
 * @param repositoryUrl provisioned workspace URL for workspace attempts, or null when the
 *     attempt grades inline in the browser (also at READY)
 * @param requestedCourseId course originally requested by Motor
 * @param workspaceReady whether the workspace has been provisioned
 * @param status additive provisioning state (PROVISIONING, READY or FAILED), or null when the
 *     response only carries {@code workspace_ready}
 * @param failureCode remote reason code reported when {@code status} is FAILED, or null otherwise
 * @param activationSupported whether the peer accepts the explicit activation command
 * @param activationRequired whether the create request opted into explicit activation
 * @param desktopRequired whether the trusted challenge metadata requires a desktop session
 * @param desktopConnected whether a live authenticated desktop session currently exists
 * @param desktopSessionId live session identity, or null
 * @param desktopLastSignalAt last accepted heartbeat, or null
 * @param heartbeatIntervalSec heartbeat interval the peer uses, or null
 * @param workspaceReadyAt instant READY was reached, or null
 * @param preparationDeadlineAt preparation budget deadline while PROVISIONING, or null
 * @param technicalDeadlineAt finite pre-activation wait bound, or null
 * @param absoluteDeadlineAt challenge absolute deadline, or null
 * @param activatedAt applied activation instant, or null
 * @param activationKey activation identity applied by the peer, or null
 * @param activationStartedAt academic start applied by the peer, or null
 * @param activationDeadline deadline applied by the peer, or null
 * @param dataPlaneAllowed whether the peer currently allows the solving data plane
 * @param activationState PENDING, ACTIVE, ABORTED or NOT_REQUIRED, or null
 * @param technicalAbortedAt instant of the peer-owned technical abort, or null
 * @param technicalAbortReason stable peer abort reason, or null
 * @param cleanupState NOT_REQUIRED, PENDING, CONFIRMED or PRESERVED, or null
 * @param cleanupReason stable cleanup reason, or null
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record PracticalAttemptProvisioningStatusResponse(
        @JsonProperty("attempt_id")
        UUID attemptId,

        @JsonProperty("student_id")
        UUID studentId,

        @JsonProperty("course_id")
        String courseId,

        @JsonProperty("repository_url")
        String repositoryUrl,

        @JsonProperty("requested_course_id")
        UUID requestedCourseId,

        @JsonProperty("workspace_ready")
        boolean workspaceReady,

        @JsonProperty("status")
        String status,

        @JsonProperty("failure_code")
        String failureCode,

        @JsonProperty("activation_supported")
        Boolean activationSupported,

        @JsonProperty("activation_required")
        Boolean activationRequired,

        @JsonProperty("desktop_required")
        Boolean desktopRequired,

        @JsonProperty("desktop_connected")
        Boolean desktopConnected,

        @JsonProperty("desktop_session_id")
        String desktopSessionId,

        @JsonProperty("desktop_last_signal_at")
        Instant desktopLastSignalAt,

        @JsonProperty("heartbeat_interval_sec")
        Integer heartbeatIntervalSec,

        @JsonProperty("workspace_ready_at")
        Instant workspaceReadyAt,

        @JsonProperty("preparation_deadline_at")
        Instant preparationDeadlineAt,

        @JsonProperty("technical_deadline_at")
        Instant technicalDeadlineAt,

        @JsonProperty("absolute_deadline_at")
        Instant absoluteDeadlineAt,

        @JsonProperty("activated_at")
        Instant activatedAt,

        @JsonProperty("activation_key")
        UUID activationKey,

        @JsonProperty("activation_started_at")
        Instant activationStartedAt,

        @JsonProperty("activation_deadline")
        Instant activationDeadline,

        @JsonProperty("data_plane_allowed")
        Boolean dataPlaneAllowed,

        @JsonProperty("activation_state")
        String activationState,

        @JsonProperty("technical_aborted_at")
        Instant technicalAbortedAt,

        @JsonProperty("technical_abort_reason")
        String technicalAbortReason,

        @JsonProperty("cleanup_state")
        String cleanupState,

        @JsonProperty("cleanup_reason")
        String cleanupReason) {

    /**
     * Backward-compatible constructor without the additive provisioning status.
     *
     * @param targetAttemptId remote attempt identifier
     * @param targetStudentId remote attempt owner
     * @param targetCourseId Tema 05's own course identifier
     * @param targetRepositoryUrl provisioned workspace URL
     * @param targetRequestedCourseId course originally requested by Motor
     * @param targetWorkspaceReady whether the workspace has been provisioned
     */
    public PracticalAttemptProvisioningStatusResponse(
            UUID targetAttemptId,
            UUID targetStudentId,
            String targetCourseId,
            String targetRepositoryUrl,
            UUID targetRequestedCourseId,
            boolean targetWorkspaceReady) {
        this(targetAttemptId, targetStudentId, targetCourseId, targetRepositoryUrl, targetRequestedCourseId,
                targetWorkspaceReady, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null);
    }
}
