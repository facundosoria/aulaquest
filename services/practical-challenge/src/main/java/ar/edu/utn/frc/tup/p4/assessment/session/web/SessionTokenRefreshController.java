package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.ContractVersionPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionTokenRefreshService;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.RefreshRequest;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.RefreshResponse;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Public route the desktop app calls to renew its session token (SES-006). The token
 * device signature proves the app still holds the key it paired with.
 *
 * <p>The request is authenticated by a fresh signature from the paired device; no
 * assessment JWT is required to renew an expired one.
 */
@Tag(name = "Assessment sessions (public)", description = "Pairing of the desktop app with an attempt")
@RestController
@RequestMapping("${app.api.public-path}/assessment/sessions/{sessionId}/token/refresh")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class SessionTokenRefreshController {

    /** Contract version check. */
    private final ContractVersionPolicy contractVersions;

    /** Renewal use case. */
    private final SessionTokenRefreshService service;

    /**
     * Renews the token of the session.
     * @param contractVersion the contract version the app speaks, {@code MAJOR.MINOR}
     * @param sessionId the session to renew
     * @param request the signed renewal
     * @return the new token and its expiry
     */
    @Operation(
            summary = "Renew the session token",
            description = "Replaces the token if the request is signed with the device key of the session. The "
                    + "old token keeps working for a short overlap. Renewing never extends the attempt: the new "
                    + "token never outlives the deadline plus the final grace.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Token renewed",
                    content = @Content(schema = @Schema(implementation = RefreshResponse.class))),
            @ApiResponse(responseCode = "400",
                    description = "Unsupported contract version (unsupported-contract-version) or invalid body "
                            + "(validation-error, malformed-request-body)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "401",
                    description = "The session is inactive or the paired device signature is invalid",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "403", description = "The token belongs to another session (access-denied)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping
    public ResponseEntity<RefreshResponse> refresh(
            @RequestHeader(value = PublicSessionController.CONTRACT_HEADER, required = false) String contractVersion,
            @PathVariable UUID sessionId,
            @RequestBody RefreshRequest request) {
        contractVersions.require(contractVersion);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(RefreshResponse.from(
                        service.refresh(sessionId, request.signedAt(), request.signature())));
    }
}
