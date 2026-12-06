package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Backup existence/idempotency check for Motor: confirms an attempt and carries
 * the references Motor needs to detect drift between what it requested and what
 * this service actually resolved, plus, with the asynchronous provisioning on,
 * the phase of the workspace. Requires the MS role: see
 * {@code AttemptQueryController#provisioningStatus}.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class AttemptProvisioningStatusResponse {

    /**
     * The attempt id.
     */
    @JsonProperty("attempt_id")
    private String attemptId;

    /**
     * The id of the student who owns the attempt.
     */
    @JsonProperty("student_id")
    private String studentId;

    /**
     * The id of the course the attempted challenge belongs to.
     */
    @JsonProperty("course_id")
    private String courseId;

    /**
     * The URL of the student's provisioned repository.
     */
    @JsonProperty("repository_url")
    private String repositoryUrl;

    /**
     * The commit sha of the challenge template this service actually
     * resolved the student repository from (the challenge's own
     * {@code versionCommitSha} at read time; not a per-attempt frozen pin).
     */
    @JsonProperty("version_commit_sha")
    private String versionCommitSha;

    /**
     * The course id the caller requested when opening this attempt, if any.
     */
    @JsonProperty("requested_course_id")
    private String requestedCourseId;

    /**
     * The template commit sha the caller requested when opening this
     * attempt, if any.
     */
    @JsonProperty("requested_template_commit_sha")
    private String requestedTemplateCommitSha;

    /**
     * Whether the student workspace was provisioned. With the asynchronous
     * provisioning off it is always {@code true} when this response exists: the
     * workspace is provisioned synchronously before the attempt row is persisted
     * (see {@code AttemptService#start}). With the flag on it is exactly
     * {@code status == READY}.
     */
    @JsonProperty("workspace_ready")
    private boolean workspaceReady;

    /**
     * Phase of the student workspace: PROVISIONING, READY or FAILED. Present only
     * while the asynchronous provisioning is on; a missing value means READY,
     * exactly like every attempt that predates the phase.
     */
    @JsonProperty("status")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private ProvisioningStatus status;

    /**
     * Stable code of the failure that left the workspace FAILED. Present only
     * while the asynchronous provisioning is on and the phase is FAILED.
     */
    @JsonProperty("failure_code")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String failureCode;

    /** This revision knows the activation lifecycle. Missing means an older Practical. */
    @JsonProperty("activation_supported")
    private boolean activationSupported;

    /** The attempt opted into the activation lifecycle. */
    @JsonProperty("activation_required")
    private boolean activationRequired;

    /** The attempt needs a connected desktop to activate (workspace-backed). */
    @JsonProperty("desktop_required")
    private boolean desktopRequired;

    /**
     * Whether the desktop can take the activation at read time: a live
     * authenticated session and, with the readiness signal required
     * ({@code require-desktop-ready}), one that finished preparing and is
     * ready to clone. The Motor activates on it.
     */
    @JsonProperty("desktop_connected")
    private boolean desktopConnected;

    /** Active session that proves the connection, when there is one. */
    @JsonProperty("desktop_session_id")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String desktopSessionId;

    /** Last accepted signal of that session. */
    @JsonProperty("desktop_last_signal_at")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Instant desktopLastSignalAt;

    /** Configured heartbeat interval of the assessment session. */
    @JsonProperty("heartbeat_interval_sec")
    private int heartbeatIntervalSec;

    /** Instant the workspace became READY, null before that. */
    @JsonProperty("workspace_ready_at")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Instant workspaceReadyAt;

    /** Two-minute preparation limit while PROVISIONING, null afterwards. */
    @JsonProperty("preparation_deadline_at")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Instant preparationDeadlineAt;

    /** Next technical instant bounding the pending attempt, null once activated. */
    @JsonProperty("technical_deadline_at")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Instant technicalDeadlineAt;

    /** Absolute availability cap sent at creation. */
    @JsonProperty("absolute_deadline_at")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Instant absoluteDeadlineAt;

    /** Instant the authoritative activation was applied. */
    @JsonProperty("activated_at")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Instant activatedAt;

    /** Immutable activation identity applied by the Motor. */
    @JsonProperty("activation_key")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String activationKey;

    /** Authoritative academic start applied at activation. */
    @JsonProperty("activation_started_at")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Instant activationStartedAt;

    /** Authoritative academic deadline applied at activation. */
    @JsonProperty("activation_deadline")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Instant activationDeadline;

    /** Whether the data plane of the attempt is open now. */
    @JsonProperty("data_plane_allowed")
    private boolean dataPlaneAllowed;

    /** PENDING, ACTIVE, ABORTED or NOT_REQUIRED. */
    @JsonProperty("activation_state")
    private String activationState;

    /** Instant of a terminal technical abort. */
    @JsonProperty("technical_aborted_at")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Instant technicalAbortedAt;

    /** Stable reason of a terminal technical abort. */
    @JsonProperty("technical_abort_reason")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String technicalAbortReason;

    /** Durable repository cleanup phase. */
    @JsonProperty("cleanup_state")
    private String cleanupState;

    /** Stable cleanup reason, may be null. */
    @JsonProperty("cleanup_reason")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String cleanupReason;
}
