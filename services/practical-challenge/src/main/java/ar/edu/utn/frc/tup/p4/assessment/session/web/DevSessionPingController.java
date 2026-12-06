package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionLivenessService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.util.Set;
import java.util.UUID;

/**
 * Dev-only stand-in for container routes of the other epics. The gateway identity
 * filter authenticates the propagated assessment principal; answers come from that
 * principal, never from request-supplied identity. This controller is dev-profile only.
 */
@Tag(name = "Assessment (dev)", description = "Development helpers of the assessment module")
@RestController
@Profile("dev")
@ConditionalOnProperty(prefix = "app.assessment.mock", name = "enabled", havingValue = "true")
@RequestMapping("${app.api.private-path}/assessment/sessions/{sessionId}/dev")
@SuppressWarnings("PMD.CommentSize")
@RequiredArgsConstructor
public class DevSessionPingController {

    /** Connection state. */
    private final SessionLivenessService liveness;

    /** Time source. */
    private final Clock clock;

    /**
     * What the token proves.
     *
     * @param sessionId the session of the token
     * @param attemptId the attempt of the session
     * @param studentId the student of the session
     * @param scopes the permissions of the session
     */
    public record Pong(@JsonProperty("session_id") UUID sessionId,
            @JsonProperty("attempt_id") String attemptId,
            @JsonProperty("student_id") String studentId,
            @JsonProperty("scopes") Set<SessionScope> scopes) {
    }

    /**
     * Proves the session token works and shows who it identifies.
     * @param principal the principal the token filter stored
     * @param scope the permission to require, for example {@code INGEST}; none when absent
     * @return who the token identifies
     */
    @Operation(summary = "Prove a session token and its permission (dev profile only)")
    @GetMapping("/ping")
    public Pong ping(@RequestAttribute(SessionPrincipal.ATTRIBUTE) SessionPrincipal principal,
            @Parameter(description = "Permission the call requires") @RequestParam(required = false) String scope) {
        return new Pong(principal.sessionId(), principal.attemptId(), principal.studentId(), principal.scopes());
    }

    /**
     * Development connection signal. The real signal is every accepted batch (HU-09);
     * this route stays for the dev profile, which runs on H2 without the PostgreSQL batch
     * store. The token filter requires the INGEST scope.
     * @param principal the principal the token filter stored
     * @return no content
     */
    @Operation(summary = "Send a connection signal (dev profile only)")
    @PostMapping("/heartbeat")
    public ResponseEntity<Void> heartbeat(@RequestAttribute(SessionPrincipal.ATTRIBUTE) SessionPrincipal principal) {
        liveness.recordSignal(principal.sessionId(), clock.instant());
        return ResponseEntity.noContent().build();
    }
}
