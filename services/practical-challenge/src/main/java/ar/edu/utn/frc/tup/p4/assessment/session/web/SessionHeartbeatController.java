package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionLivenessService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;

/**
 * Authenticated connection signal of a paired desktop. It lets the app keep its
 * session alive while the repository is still being prepared and before the IDE
 * or the clone exists, without persisting any academic event. The real activity
 * signal keeps being every accepted telemetry batch. The same controller receives
 * the signal that the app finished preparing and is ready to clone.
 */
@Tag(name = "Assessment sessions", description = "Pairing of an attempt with the desktop app")
@RestController
@RequestMapping("${app.api.private-path}/assessment/sessions/{sessionId}")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class SessionHeartbeatController {

    /** Connection state of the session. */
    private final SessionLivenessService liveness;

    /** Server time source. */
    private final Clock clock;

    /**
     * Records a connection signal of the authenticated session.
     * @param principal the session the token filter authenticated
     * @return no content
     */
    @Operation(summary = "Send a connection signal of the paired desktop",
            description = "Requires the assessment session token and INGEST scope. Records the server timestamp "
                    + "as liveness only; it persists no academic event and no repository data.")
    @PostMapping("/heartbeat")
    public ResponseEntity<Void> heartbeat(
            @RequestAttribute(SessionPrincipal.ATTRIBUTE) SessionPrincipal principal) {
        liveness.recordSignal(principal.sessionId(), clock.instant());
        return ResponseEntity.noContent().build();
    }

    /**
     * Records that the desktop app of the authenticated session finished preparing and is ready
     * to clone. Idempotent: the first moment is kept.
     * @param principal the session the token filter authenticated
     * @return no content
     */
    @Operation(summary = "Tell that the paired desktop is ready to clone",
            description = "Requires the assessment session token and INGEST scope. The app sends it when it reaches "
                    + "the activation wait, after its images and workspace are prepared, and repeats it on every "
                    + "wait. Practical keeps the first moment on the session (a new pairing starts without it) "
                    + "and also counts it as a connection signal. With "
                    + "app.assessment.activation.require-desktop-ready (on by default), for an attempt that asked "
                    + "for activation the Motor sees the desktop connected, and the activation is accepted, only "
                    + "once the active session recorded it.")
    @PostMapping("/ready")
    public ResponseEntity<Void> ready(
            @RequestAttribute(SessionPrincipal.ATTRIBUTE) SessionPrincipal principal) {
        liveness.recordDesktopReady(principal.sessionId(), clock.instant());
        return ResponseEntity.noContent().build();
    }
}
