package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionStatusService;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.SessionLifecycleStatusResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only lifecycle status for the paired desktop, authenticated with the
 * assessment session token. It works while the workspace is preparing and after
 * a terminal technical abort, so the app can wait cheaply or show the reason
 * without the person session-status route.
 */
@Tag(name = "Assessment sessions", description = "Pairing of an attempt with the desktop app")
@RestController
@RequestMapping("${app.api.private-path}/assessment/sessions/{sessionId}")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class SessionLifecycleController {

    /** Lifecycle status use case. */
    private final SessionStatusService service;

    /**
     * Reads the lifecycle of the attempt of the authenticated session.
     * @param principal the session the token filter authenticated
     * @return the lifecycle status
     */
    @Operation(summary = "Read the lifecycle status with the assessment session token",
            description = "Observational read allowed while the workspace prepares and after a terminal abort. "
                    + "Requires the assessment contract header and the INGEST scope.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Lifecycle status",
                    content = @Content(schema = @Schema(implementation = SessionLifecycleStatusResponse.class))),
            @ApiResponse(responseCode = "401", description = "Session token invalid or unknown"),
            @ApiResponse(responseCode = "403", description = "The session does not belong to the attempt")
    })
    @GetMapping("/status")
    public SessionLifecycleStatusResponse status(
            @RequestAttribute(SessionPrincipal.ATTRIBUTE) SessionPrincipal principal) {
        return service.lifecycleOf(principal.sessionId(), principal.attemptId());
    }
}
