package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;

import java.time.Instant;
import java.util.Optional;

/**
 * Server-derived connection truth of an attempt: whether a currently live,
 * authenticated desktop session exists. It is computed from the stored session
 * row and the server clock every time it is read; it never trusts a value sent
 * by a browser or by a caller.
 *
 * @param state NONE, CONNECTED or DISCONNECTED
 * @param sessionId the active session, null when there is none
 * @param sessionCreatedAt creation instant of the active session, null when none
 * @param lastSignalAt last accepted signal of the active session, null when none
 * @param validUntil last instant the current heartbeat rule still considers the session connected, null when none
 * @param heartbeatIntervalSec configured heartbeat interval
 * @param desktopReadyAt moment the active session said it finished preparing and is ready to clone,
 *     null when it did not say it yet or there is no active session
 */
@SuppressWarnings("PMD.CommentSize")
public record AttemptConnectionState(String state, String sessionId, Instant sessionCreatedAt,
        Instant lastSignalAt, Instant validUntil, int heartbeatIntervalSec, Instant desktopReadyAt) {

    /** No active session exists for the attempt. */
    public static final String NONE = "NONE";

    /** An active session exists and satisfies the current liveness rule. */
    public static final String CONNECTED = "CONNECTED";

    /** An active session exists but is offline, silent or expired. */
    public static final String DISCONNECTED = "DISCONNECTED";

    /** The heartbeat valid-until window is this many heartbeat intervals after the last signal. */
    private static final long HEARTBEAT_VALIDITY_MULTIPLIER = 3L;

    /**
     * Evaluates the connection truth of an attempt.
     * @param active the active session, empty when there is none
     * @param now the server instant of the read
     * @param heartbeatIntervalSec the configured heartbeat interval
     * @param threshold the shared cutoff before which a signal is silent
     * @return the derived state
     */
    public static AttemptConnectionState evaluate(Optional<AssessmentSessionEntity> active, Instant now,
            int heartbeatIntervalSec, Instant threshold) {
        AssessmentSessionEntity session = active.orElse(null);
        if (session == null || !session.isActive()) {
            return new AttemptConnectionState(NONE, null, null, null, null, heartbeatIntervalSec, null);
        }
        Instant lastSignal = session.getLastSignalAt();
        Instant validUntil = lastSignal == null ? null
                : lastSignal.plusSeconds(heartbeatIntervalSec * HEARTBEAT_VALIDITY_MULTIPLIER);
        boolean connected = session.getLiveness() == SessionLiveness.ONLINE
                && session.getTokenExpiresAt().isAfter(now)
                && lastSignal != null && lastSignal.isAfter(threshold);
        return new AttemptConnectionState(connected ? CONNECTED : DISCONNECTED, session.getId().toString(),
                session.getCreatedAt(), lastSignal, validUntil, heartbeatIntervalSec, session.getDesktopReadyAt());
    }

    /**
     * Tells whether the active session said it finished preparing and is ready to clone.
     * @return true once the active session recorded it
     */
    public boolean desktopReady() {
        return desktopReadyAt != null;
    }

    /**
     * Tells whether a currently connected desktop exists.
     * @return true only for {@link #CONNECTED}
     */
    public boolean connected() {
        return CONNECTED.equals(state);
    }
}
