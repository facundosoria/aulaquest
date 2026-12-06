package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.mock.InMemorySessionEventSink;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Dev-only view of the events the mocked activity record (M3) holds for a session, to
 * demonstrate the flow. A student can only see the events of their own session. It
 * does not exist outside the dev profile, nor when the events go to the real record.
 */
@Tag(name = "Assessment (dev)", description = "Development helpers of the assessment module")
@RestController
@Profile("dev")
@ConditionalOnExpression("${app.assessment.mock.enabled:false} and ${app.assessment.mock.in-memory-events:true}")
@RequestMapping("${app.api.private-path}/assessment/dev/sessions/{sessionId}/events")
@SuppressWarnings("PMD.CommentSize")
public class DevSessionEventsController {

    /** Looks sessions up. */
    private final SessionStore sessions;

    /** The mocked activity record. */
    private final InMemorySessionEventSink events;

    /** Persisted attempts used to resolve organization ownership. */
    private AttemptJpaRepository attempts;

    /** Organization ownership checks for persisted attempts. */
    private OrganizationAccess organizationAccess;

    /**
     * Creates the controller.
     * @param sessionStore looks sessions up
     * @param eventSink the mocked activity record
     */
    public DevSessionEventsController(SessionStore sessionStore, InMemorySessionEventSink eventSink) {
        this.sessions = sessionStore;
        this.events = eventSink;
    }

    /**
     * Wires persisted attempts for organization checks.
     * @param attemptRepository persisted attempt repository
     */
    @Autowired(required = false)
    public void setAttempts(AttemptJpaRepository attemptRepository) {
        this.attempts = attemptRepository;
    }

    /**
     * Wires organization checks for the session's persisted attempt.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * An event of the record.
     *
     * @param type the event type
     * @param payload the event payload
     * @param at the moment it was appended
     */
    public record EventView(String type, Map<String, Object> payload, Instant at) {
    }

    /**
     * Lists the events of a session of the caller.
     * @param sessionId the session
     * @param callerId the student identifier supplied by the gateway
     * @return the events, oldest first
     */
    @Operation(summary = "Events of an own session (dev profile only)")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Events of the session"),
            @ApiResponse(responseCode = "403", description = "Session not the caller's (access-denied)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Session not found (session-not-found)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.my-attempt.read", legacyRoles = {"STUDENT"})
    @GetMapping
    public List<EventView> list(@PathVariable UUID sessionId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        AssessmentSessionEntity session = sessions.findById(sessionId).orElseThrow(SessionNotFoundException::new);
        if (attempts != null) {
            var attempt = attempts.findById(session.getAttemptId())
                    .orElseThrow(() -> organizationAccess != null && organizationAccess.isMultiOrgMode()
                            ? new ResourceNotFoundException() : new AssessmentAccessDeniedException());
            if (organizationAccess != null) {
                organizationAccess.requireAttempt(attempt);
            }
        }
        if (!callerId.equals(session.getStudentId())) {
            throw new AssessmentAccessDeniedException();
        }
        return events.eventsOf(sessionId).stream()
                .map(event -> new EventView(event.type(), event.payload(), event.at()))
                .toList();
    }
}
