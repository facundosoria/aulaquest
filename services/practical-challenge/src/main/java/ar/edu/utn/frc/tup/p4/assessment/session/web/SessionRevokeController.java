package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionRevocationService;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.RevokeProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.RevokeRequest;
import ar.edu.utn.frc.tup.p4.config.CallerRoles;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Private route an administrator uses to revoke a session (SES-007). Only the
 * roles of revoke-roles may; the professor permission is pending an agreement.
 */
@Tag(name = "Assessment sessions", description = "Pairing of an attempt with the desktop app")
@RestController
@RequestMapping("${app.api.private-path}/assessment/sessions/{sessionId}/revoke")
@RequiredArgsConstructor
public class SessionRevokeController {

    /** Revocation use case. */
    private final SessionRevocationService service;

    /** Roles allowed to revoke. */
    private final RevokeProperties properties;

    /**
     * Revokes a session at once.
     * @param sessionId the session
     * @param authentication the caller, as identified by the gateway
     * @param request why it is revoked
     * @return no content
     */
    @Operation(summary = "Revoke a session",
            description = "The session fails on its very next request. The attempt and its deadline are not touched.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Session revoked"),
            @ApiResponse(responseCode = "400", description = "The reason is missing or has the wrong length "
                    + "(validation-error)", content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "403", description = "The caller has no revoking role (access-denied)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Session not found (session-not-found)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "409", description = "The session is already closed (session-not-active)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping
    public ResponseEntity<Void> revoke(@PathVariable UUID sessionId, Authentication authentication,
            @RequestBody RevokeRequest request) {
        if (!CallerRoles.hasAnyRole(authentication, properties.revokeRoles())) {
            throw new AssessmentAccessDeniedException();
        }
        service.revokeByAdmin(sessionId, authentication.getName(), request.reason());
        return ResponseEntity.noContent().build();
    }
}
