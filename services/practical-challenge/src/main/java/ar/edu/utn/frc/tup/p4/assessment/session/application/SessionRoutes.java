package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;

import java.util.Locale;
import java.util.Optional;

/**
 * The permission each container-facing route of a session needs (CON-300). The routes
 * of the other epics register their permission here as they are built. A route that
 * is not listed needs only a valid gateway-propagated assessment identity.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.PreserveStackTrace"})
public final class SessionRoutes {

    /** Route that a development helper uses to prove the token and scopes work. */
    public static final String DEV_PING = "dev/ping";

    /**
     * Route of the development connection signal, which needs the INGEST scope. The real
     * signal is every accepted batch (HU-09); this one serves the dev profile on H2.
     */
    public static final String DEV_HEARTBEAT = "dev/heartbeat";

    /**
     * Route of the authenticated connection signal of the paired desktop. It needs
     * the INGEST scope and records liveness only, so it is allowed while the
     * workspace is still being prepared.
     */
    public static final String HEARTBEAT = "heartbeat";

    /**
     * Route of the signal that the paired desktop finished preparing and is ready to
     * clone. Like the heartbeat, it needs the INGEST scope and is allowed while the
     * attempt still waits for its activation.
     */
    public static final String READY = "ready";

    /**
     * Route that registers a finished run the desktop app observed (TML-003). It
     * needs the INGEST scope: the observation is environment evidence.
     */
    public static final String RUN_OBSERVATION = "runs";

    /** Route that reads the equipped and owned robot skins of the session student. */
    public static final String ROBOT_SKINS = "robot-skins";

    /** Route that equips a robot skin for the session student. */
    public static final String ROBOT_SKIN = "robot-skin";

    private SessionRoutes() {
    }

    /**
     * Tells whether the route belongs to the robot-skin bridge, which needs the INGEST scope.
     * @param route the part of the path after {@code /sessions/{sessionId}/}
     * @return true for the read and the equip routes
     */
    public static boolean isRobotSkin(String route) {
        return ROBOT_SKINS.equals(route) || ROBOT_SKIN.equals(route);
    }

    /**
     * Gives the permission a route needs.
     * @param route the part of the path after {@code /sessions/{sessionId}/}
     * @param devScope the {@code scope} query parameter, honoured only by the development ping
     * @return the permission, or empty when the route needs none
     */
    public static Optional<SessionScope> requiredScope(String route, String devScope) {
        if (route.startsWith("batches") || DEV_HEARTBEAT.equals(route) || HEARTBEAT.equals(route)
                || READY.equals(route) || "status".equals(route) || route.startsWith("stack-layer/")
                || isRobotSkin(route)) {
            return Optional.of(SessionScope.INGEST);
        }
        if (RUN_OBSERVATION.equals(route)) {
            return Optional.of(SessionScope.INGEST);
        }
        if (route.startsWith("ai/")) {
            return Optional.of(SessionScope.AI);
        }
        if (route.startsWith("git/")) {
            return Optional.of(SessionScope.GIT);
        }
        if (DEV_PING.equals(route) && devScope != null) {
            return Optional.of(devScopeOf(devScope));
        }
        return Optional.empty();
    }

    private static SessionScope devScopeOf(String devScope) {
        try {
            return SessionScope.valueOf(devScope.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            throw new AssessmentAccessDeniedException();
        }
    }
}
