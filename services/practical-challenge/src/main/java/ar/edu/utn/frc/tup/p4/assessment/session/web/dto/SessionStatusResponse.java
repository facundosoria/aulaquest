package ar.edu.utn.frc.tup.p4.assessment.session.web.dto;

import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * What the student sees of the session of an attempt (SES-008, SES-011).
 *
 * @param session NONE, ACTIVE, ENDED, REVOKED or EXPIRED
 * @param connection ONLINE or OFFLINE while active
 * @param lastSignalAt last signal while active
 * @param deadline deadline of the attempt
 * @param closedAt when the attempt closed
 * @param closeReason SUBMIT or EXPIRED
 * @param acceptingPendingActivityUntil end of the grace, while it runs
 * @param workspaceStatus PROVISIONING, READY or FAILED while the asynchronous
 *        provisioning is on; null (absent) when it is off or for a legacy
 *        attempt, which clients must read as READY
 * @param activationSupported whether the peer supports the activation lifecycle
 * @param activationRequired whether the attempt must be activated before the data plane opens
 * @param activationState activation state of the attempt
 * @param activatedAt instant the activation was applied
 * @param activationDeadline academic deadline set by the activation
 * @param preparationDeadlineAt technical deadline of the repository preparation
 * @param technicalDeadlineAt technical deadline while the attempt waits for the desktop
 * @param workspaceReadyAt instant the repository became READY
 * @param technicalAbortedAt instant of the terminal technical abort
 * @param technicalAbortReason stable technical abort reason
 * @param cleanupState durable cleanup phase of the attempt repository
 * @param cleanupReason stable cleanup reason, may be null
 * @param acceptsLateDelivery true when the attempt stays open past its deadline for a late delivery (MARK_LATE)
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Session and connection state of an attempt")
public record SessionStatusResponse(
        @Schema(example = "ACTIVE") String session,
        @Schema(example = "ONLINE") String connection,
        @JsonProperty("last_signal_at") Instant lastSignalAt,
        Instant deadline,
        @JsonProperty("closed_at") Instant closedAt,
        @JsonProperty("close_reason") @Schema(example = "SUBMIT") String closeReason,
        @JsonProperty("accepting_pending_activity_until") Instant acceptingPendingActivityUntil,
        @JsonProperty("workspace_status") @JsonInclude(JsonInclude.Include.NON_NULL)
        ProvisioningStatus workspaceStatus,
        @JsonProperty("activation_supported") boolean activationSupported,
        @JsonProperty("activation_required") boolean activationRequired,
        @JsonProperty("activation_state") String activationState,
        @JsonProperty("activated_at") Instant activatedAt,
        @JsonProperty("activation_deadline") Instant activationDeadline,
        @JsonProperty("preparation_deadline_at") Instant preparationDeadlineAt,
        @JsonProperty("technical_deadline_at") Instant technicalDeadlineAt,
        @JsonProperty("workspace_ready_at") Instant workspaceReadyAt,
        @JsonProperty("technical_aborted_at") Instant technicalAbortedAt,
        @JsonProperty("technical_abort_reason") String technicalAbortReason,
        @JsonProperty("cleanup_state") String cleanupState,
        @JsonProperty("cleanup_reason") String cleanupReason,
        @JsonProperty("accepts_late_delivery") boolean acceptsLateDelivery) {
}
