package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.assessment.session.application.IssuedPairingCode;
import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.PairingCodeResponse;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Private API a student uses to get the one-time code that opens an attempt in
 * the desktop app (SES-001, CON-205).
 */
@Tag(name = "Assessment sessions", description = "Pairing of an attempt with the desktop app")
@RestController
@RequestMapping("${app.api.private-path}/assessment/attempts/{attemptId}/pairing-codes")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class PairingCodeController {

    /** Pairing code use case. */
    private final PairingCodeService service;

    /** Chooses how the answer is written for the runtime the caller launches (container or vm). */
    private final LaunchRuntimeRegistry runtimes;

    /**
     * Issues a pairing code for an attempt of the caller. A new code invalidates
     * the previous one of the same attempt.
     * @param attemptId the attempt to open in the app
     * @param callerId the student identifier supplied by the gateway
     * @param runtime the desktop runtime to launch, {@code container} (default) or {@code vm}
     * @param lang language of the one-line launch commands, {@code en} (default), {@code es} or {@code pt}
     * @return the code, its expiry, the launch link and the optional one-liners
     */
    @Operation(
            summary = "Issue a pairing code",
            description = "Issues a one-time code, valid for a few minutes, to open an in-progress attempt of "
                    + "the caller in the desktop app. A previous code of the attempt stops working.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Code issued",
                    content = @Content(schema = @Schema(implementation = PairingCodeResponse.class))),
            @ApiResponse(responseCode = "403", description = "Attempt not found or not the caller's (access-denied)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "409",
                    description = "Attempt not in progress (attempt-not-active), environment not "
                            + "eligible (environment-not-eligible) or concurrent requests kept colliding, "
                            + "ask again (pairing-code-conflict)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "429", description = "Too many codes for the attempt (rate-limited)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "503",
                    description = "The pairing code pepper is not configured, or the eligibility / deadline "
                            + "rules are not implemented yet (assessment-not-configured)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.attempt.write", legacyRoles = {"STUDENT"})
    @PostMapping
    public ResponseEntity<PairingCodeResponse> issue(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @RequestParam(name = "runtime", required = false) String runtime,
            @RequestParam(name = "lang", required = false) String lang) {
        IssuedPairingCode issued = service.issue(attemptId, callerId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(runtimes.resolve(runtime).describe(issued, InstallLanguage.of(lang)));
    }
}
