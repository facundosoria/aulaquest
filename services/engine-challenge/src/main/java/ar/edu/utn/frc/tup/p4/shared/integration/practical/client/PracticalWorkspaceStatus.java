package ar.edu.utn.frc.tup.p4.shared.integration.practical.client;

import java.time.Instant;
import java.util.UUID;

/**
 * Tema 05's provisioning, connection and activation state for a practical attempt workspace.
 *
 * <p>Capability and connection members are nullable on purpose: a missing field is unknown,
 * never a connected desktop or an activation-capable peer.
 *
 * @param state current workspace provisioning state
 * @param failureCode remote reason code reported when the state is FAILED, or null otherwise
 * @param activationRequired whether the create request opted into explicit activation
 * @param activationSupported whether the peer accepts the activation command
 * @param desktopRequired whether the trusted challenge metadata requires a desktop session
 * @param desktopConnected whether a live authenticated desktop session currently exists
 * @param desktopSessionId live session identity, or null
 * @param workspaceReadyAt instant READY was reached, or null
 * @param technicalDeadlineAt finite bound of the pre-activation wait, or null when unbounded
 * @param absoluteDeadlineAt challenge absolute deadline, or null
 * @param activatedAt applied activation instant, or null
 * @param activationDeadline deadline the activation applied, or null when unlimited
 * @param activationKey activation identity applied by the peer, or null
 * @param technicalAbortedAt instant of the peer-owned technical abort, or null
 * @param technicalAbortReason stable peer abort reason, or null
 * @param activationState PENDING, ACTIVE, ABORTED or NOT_REQUIRED, or null for a legacy peer
 * @param cleanupState NOT_REQUIRED, PENDING, CONFIRMED or PRESERVED, or null
 * @param cleanupReason stable cleanup reason, or null
 */
@SuppressWarnings("PMD.CommentSize")
public record PracticalWorkspaceStatus(
        State state,
        String failureCode,
        Boolean activationRequired,
        Boolean activationSupported,
        Boolean desktopRequired,
        Boolean desktopConnected,
        String desktopSessionId,
        Instant workspaceReadyAt,
        Instant technicalDeadlineAt,
        Instant absoluteDeadlineAt,
        Instant activatedAt,
        Instant activationDeadline,
        UUID activationKey,
        Instant technicalAbortedAt,
        String technicalAbortReason,
        String activationState,
        String cleanupState,
        String cleanupReason) {

    /** Legacy two-field status: an older peer whose activation capabilities are unknown. */
    public PracticalWorkspaceStatus(State targetState, String targetFailureCode) {
        this(targetState, targetFailureCode, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null);
    }

    /** Whether this peer explicitly reports both the opt-in and the activation capability. */
    public boolean activationCapable() {
        return Boolean.TRUE.equals(activationSupported) && Boolean.TRUE.equals(activationRequired);
    }

    /** Whether the peer already aborted this attempt technically. */
    public boolean aborted() {
        return technicalAbortedAt != null || "ABORTED".equals(activationState);
    }

    /** Workspace states that decide whether Motor activates or cancels an attempt. */
    public enum State {
        /** The workspace is still being created in the background. */
        PROVISIONING,
        /** The attempt is ready: its repository exists, or it grades inline in the browser. */
        READY,
        /** Provisioning failed; the attempt must be cancelled without consuming resources. */
        FAILED
    }
}
