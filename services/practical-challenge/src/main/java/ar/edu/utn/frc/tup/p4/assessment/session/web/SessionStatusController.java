package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionStatusService;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.SessionStatusResponse;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Private API a student uses to see the session of an attempt (SES-008). */
@Tag(name = "Assessment sessions", description = "Pairing of an attempt with the desktop app")
@RestController
@RequestMapping("${app.api.private-path}/assessment/attempts/{attemptId}/session-status")
@RequiredArgsConstructor
public class SessionStatusController {

    /** Status use case. */
    private final SessionStatusService service;

    /**
     * Reads the session and connection state of an attempt of the caller.
     * @param attemptId the attempt
     * @param callerId the student identifier supplied by the gateway
     * @return the status
     */
    @Operation(
            summary = "Read the session status of an attempt",
            description = "Session state, connection (online or offline), deadline and, once the attempt "
                    + "closed, when and why and until when pending activity is accepted.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Status",
                    content = @Content(schema = @Schema(implementation = SessionStatusResponse.class))),
            @ApiResponse(responseCode = "403", description = "Attempt not found or not the caller's (access-denied)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "503", description = "The close or deadline rules are not implemented yet",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.my-attempt.read", legacyRoles = {"STUDENT"})
    @GetMapping
    public SessionStatusResponse status(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return service.statusOf(attemptId, callerId);
    }
}
