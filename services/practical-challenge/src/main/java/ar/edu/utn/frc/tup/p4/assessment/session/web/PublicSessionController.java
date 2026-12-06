package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.ExchangeCommand;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionExchangeResult;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionExchangeService;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.ConsentRecord;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.ExchangeRequest;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.ExchangeResponse;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.servlet.http.HttpServletRequest;

import lombok.RequiredArgsConstructor;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public route the desktop app calls to exchange a pairing code for a session
 * (SES-002, CON-205). It is anonymous at the gateway: the code is its credential.
 */
@Tag(name = "Assessment sessions (public)", description = "Pairing of the desktop app with an attempt")
@RestController
@RequestMapping("${app.api.public-path}/assessment/sessions")
@RequiredArgsConstructor
public class PublicSessionController {

    /** Name of the header that carries the contract version (CON-200). */
    public static final String CONTRACT_HEADER = "X-Assessment-Contract";

    /** Exchange use case. */
    private final SessionExchangeService service;

    /** Works out the source of a request. */
    private final ClientIpResolver clientIps;

    /**
     * Exchanges a pairing code for a session.
     * @param contractVersion the contract version the app speaks, {@code MAJOR.MINOR}
     * @param request what the app sends
     * @param servletRequest the HTTP request, to tell its source
     * @return the session, its token, and what the app needs to work
     */
    @Operation(
            summary = "Exchange a pairing code for a session",
            description = "Validates the code, the device key, the installation id and the consent, and opens a "
                    + "session. The token is returned once and is never stored in plain text.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Session opened",
                    content = @Content(schema = @Schema(implementation = ExchangeResponse.class))),
            @ApiResponse(responseCode = "400",
                    description = "Unsupported contract version (unsupported-contract-version) or invalid "
                            + "body (validation-error, malformed-request-body)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "401", description = "Code unknown, used, expired or replaced "
                    + "(pairing-code-invalid)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "409",
                    description = "Attempt not in progress (attempt-not-active), environment not eligible "
                            + "(environment-not-eligible) or concurrent requests kept colliding, ask again "
                            + "(pairing-code-conflict)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "422", description = "Consent missing or not acceptable (consent-required)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "429", description = "Too many requests from this source (rate-limited), "
                    + "with Retry-After",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "503",
                    description = "A dependency that is not built yet is not available "
                            + "(assessment-not-configured)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping
    public ResponseEntity<ExchangeResponse> exchange(
            @RequestHeader(value = CONTRACT_HEADER, required = false) String contractVersion,
            @RequestBody ExchangeRequest request, HttpServletRequest servletRequest) {
        ExchangeRequest.Consent consent = request.consent();
        ExchangeCommand command = new ExchangeCommand(request.code(), request.devicePublicKey(),
                request.installId(),
                consent == null ? null : new ConsentRecord(consent.version(), consent.acceptedAt(),
                        consent.textHash()),
                request.appVersion(), request.os(), Boolean.TRUE.equals(request.supportsDeadlineUpload()));
        SessionExchangeResult result = service.exchange(contractVersion, clientIps.resolve(servletRequest), command);
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(ExchangeResponse.from(result));
    }
}
