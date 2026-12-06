package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptTechnicallyAbortedException;
import ar.edu.utn.frc.tup.p4.dtos.AttemptCreateRequest;
import ar.edu.utn.frc.tup.p4.dtos.AttemptResponse;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;
import ar.edu.utn.frc.tup.p4.services.AttemptService;

import lombok.RequiredArgsConstructor;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;

/**
 * Attempt creation controller. It is called "Local" because today it is
 * the only way to create an attempt, without going through Git or a real
 * Engine. The owning student id comes from the request body, brought by
 * the caller on behalf of the student (see {@link AttemptService#start}),
 * so only another microservice may call it: an end user's own token, even a
 * valid one, must never be allowed to open an attempt in someone else's name.
 */
@RestController
@RequestMapping("${app.api.private-path}/attempts")
@RequiredArgsConstructor
public class LocalAttemptCreationController {

    /**
     * Request header asking to be answered without waiting for the workspace.
     */
    static final String PREFER = "Prefer";

    /** Response header that tells the caller its preference was honored. */
    static final String PREFERENCE_APPLIED = "Preference-Applied";

    /** The preference that asks for the asynchronous answer. */
    static final String RESPOND_ASYNC = "respond-async";

    /**
     * Attempt service.
     */
    private final AttemptService service;

    /**
     * Tells whether a {@code Prefer} header value asks for {@code respond-async}.
     * The header is a comma separated list of preferences, each possibly followed by
     * parameters, and the token is compared case-insensitively.
     * @param prefer the header value, may be null
     * @return whether {@code respond-async} is among the preferences
     */
    static boolean respondAsync(String prefer) {
        return prefer != null && Arrays.stream(prefer.split(","))
                .map(preference -> preference.split(";")[0].trim())
                .anyMatch(RESPOND_ASYNC::equalsIgnoreCase);
    }

    /**
     * Starts an attempt on an existing practical challenge, on behalf of the
     * student named in the request. Only another microservice may call this.
     * @param request the data of the attempt to start
     * @param prefer the optional {@code Prefer} header; {@code respond-async} answers
     *        without waiting
     * @return the attempt started
     */
    @Operation(
            summary = "Start an attempt",
            description = "Starts a new attempt on an existing practical challenge. Requires the MS role. The "
                    + "student repository is created in the background; by default the call waits (up to "
                    + "app.attempts.provisioning.sync-wait) for it and answers 201 with the real version_commit_sha, "
                    + "the failure the synchronous generation always produced, or 503 workspace-provisioning with "
                    + "Retry-After when it is still being prepared (replaying the same attempt id resumes it). With "
                    + "'Prefer: respond-async' it answers 201 at once, with version_commit_sha null until the "
                    + "workspace is READY, and 'Preference-Applied: respond-async'; the caller polls "
                    + "GET /attempts/{id}/provisioning-status")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "201",
                    description = "Attempt started (workspace READY), or accepted (Prefer: respond-async)",
                    headers = @Header(name = PREFERENCE_APPLIED,
                            description = "respond-async when the caller asked for the asynchronous answer"),
                    content = @Content(schema = @Schema(implementation = AttemptResponse.class))),
            @ApiResponse(
                    responseCode = "400",
                    description = "Invalid data",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "The practical challenge does not exist",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "409",
                    description = "The attempt id belongs to another student or challenge, or the repository "
                            + "conflicts",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "422",
                    description = "The student has no Git account configured for the course provider "
                            + "(student-git-not-configured, params.provider)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "503",
                    description = "The student workspace is still being prepared (workspace-provisioning, with "
                            + "Retry-After), the course Git configuration is missing (workspace-not-configured), the "
                            + "Git provider is unavailable, or the student identity dependency is unavailable "
                            + "(identity-unavailable)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "500",
                    description = "Internal Server Error",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize("hasRole('MS')")
    @PostMapping
    public ResponseEntity<AttemptResponse> start(@Valid @RequestBody AttemptCreateRequest request,
            @Parameter(description = "Send respond-async to be answered without waiting for the workspace")
            @RequestHeader(value = PREFER, required = false) String prefer) {
        boolean async = respondAsync(prefer);
        AttemptResponse attempt = service.start(request, null, async);
        ResponseEntity.BodyBuilder response = ResponseEntity.status(HttpStatus.CREATED);
        if (async) {
            response.header(PREFERENCE_APPLIED, RESPOND_ASYNC);
        }
        return response.body(attempt);
    }

    /**
     * Answers a replay of a technically aborted attempt with the same recognizable
     * problem as the lifecycle route, instead of a generic 500. It never requeues.
     * @param exception the terminal technical state
     * @return the problem response
     */
    @ExceptionHandler(AttemptTechnicallyAbortedException.class)
    public ResponseEntity<ErrorApi> technicallyAborted(AttemptTechnicallyAbortedException exception) {
        return ProblemResponses.coded(HttpStatus.CONFLICT,
                PracticalErrorCode.PRACTICAL_ATTEMPT_TECHNICALLY_ABORTED,
                PracticalErrorCode.PRACTICAL_ATTEMPT_TECHNICALLY_ABORTED.legacySlug(), exception.getMessage(),
                java.util.Map.of("technical_abort_reason",
                        exception.getReason() == null ? "" : exception.getReason(),
                        "technical_aborted_at",
                        exception.getAbortedAt() == null ? "" : exception.getAbortedAt(),
                        "cleanup_state",
                        exception.getCleanupState() == null ? "" : exception.getCleanupState()));
    }
}
