package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.ContractVersionPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.RefreshRequest;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionRevocationService;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Public route the app calls on logout (SES-010), authenticated by the session
 * paired device signature. Without network nothing reaches it: the session stays
 * active until it expires or a new pairing replaces it.
 */
@Tag(name = "Assessment sessions (public)", description = "Pairing of the desktop app with an attempt")
@RestController
@RequestMapping("${app.api.public-path}/assessment/sessions/{sessionId}/logout")
@RequiredArgsConstructor
public class SessionLogoutController {

    /** Contract version check. */
    private final ContractVersionPolicy contractVersions;

    /** Revocation use case. */
    private final SessionRevocationService service;

    /**
     * Logs the session out.
     * @param contractVersion the contract version the app speaks, {@code MAJOR.MINOR}
     * @param sessionId the session to close
     * @param request device-signed logout request
     * @return no content
     */
    @Operation(summary = "Log the session out", description = "Revokes the session; its token fails from now on.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Session logged out"),
            @ApiResponse(responseCode = "400", description = "Unsupported contract version "
                    + "(unsupported-contract-version)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
    @ApiResponse(responseCode = "401", description = "Session inactive or paired device signature invalid",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping
    public ResponseEntity<Void> logout(
            @RequestHeader(value = PublicSessionController.CONTRACT_HEADER, required = false) String contractVersion,
            @PathVariable UUID sessionId, @RequestBody RefreshRequest request) {
        contractVersions.require(contractVersion);
        service.logout(sessionId, request.signedAt(), request.signature());
        return ResponseEntity.noContent().build();
    }
}
