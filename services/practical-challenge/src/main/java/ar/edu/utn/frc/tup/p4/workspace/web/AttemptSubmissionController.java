package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.CallerRoles;
import ar.edu.utn.frc.tup.p4.dtos.AttemptSubmissionDiffResponse;
import ar.edu.utn.frc.tup.p4.dtos.AttemptSubmissionResponse;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptSubmissionDiffQueryService;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptSubmissionQueryService;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.AttemptSubmissionFilesResponse;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** No repository, ref or SHA is accepted from the caller. */
@RestController
@RequestMapping("${app.api.private-path}/attempts")
@RequiredArgsConstructor
@ApiResponses({
        @ApiResponse(responseCode = "400", description = "Query parameters are not accepted",
                content = @Content(schema = @Schema(implementation = ErrorApi.class))),
        @ApiResponse(responseCode = "403", description = "Unassigned professor",
                content = @Content(schema = @Schema(implementation = ErrorApi.class))),
        @ApiResponse(responseCode = "404", description = "Missing or foreign attempt",
                content = @Content(schema = @Schema(implementation = ErrorApi.class))),
        @ApiResponse(responseCode = "503", description = "Membership or frozen submission reader unavailable",
                content = @Content(schema = @Schema(implementation = ErrorApi.class)))
})
public class AttemptSubmissionController {
    /** Authorized frozen submission query use case. */
    private final AttemptSubmissionQueryService service;
    /** Authorized frozen submission diff use case. */
    private final AttemptSubmissionDiffQueryService diffService;

    /**
     * Reads frozen submission metadata without contacting Git.
     * @param attemptId the authorized attempt identifier
     * @param authentication the authenticated caller and roles
     * @param parameters the supplied query parameters, which must be empty
     * @return the authorized read result
     */
    @RequirePermission(value = "practical-challenge.attempt.read",
            legacyRoles = {"PROFESSOR", "STUDENT", "MS"})
    @GetMapping("/{attemptId}/submission")
    @Operation(summary = "Read authorized frozen submission metadata",
            description = "Reads the stored submission reference without contacting Git. No query parameters are accepted. "
                    + "Private no-store response. See student-feedback-contract.md.")
    @ApiResponse(responseCode = "200", description = "Authorized frozen submission metadata",
            content = @Content(schema = @Schema(implementation = AttemptSubmissionResponse.class)))
    public AttemptSubmissionResponse metadata(@PathVariable String attemptId,
            @Parameter(hidden = true) Authentication authentication,
            @Parameter(hidden = true) @RequestParam java.util.Map<String, String> parameters) {
        requireNoParameters(parameters);
        return service.metadata(attemptId, authentication.getName(), CallerRoles.isStudentOnly(authentication),
                CallerRoles.isMs(authentication));
    }

    /**
     * Reads only authorized textual files from the immutable submission commit.
     * @param attemptId the authorized attempt identifier
     * @param authentication the authenticated caller and roles
     * @param parameters the supplied query parameters, which must be empty
     * @return the authorized read result
     */
    @RequirePermission(value = "practical-challenge.attempt.read",
            legacyRoles = {"PROFESSOR", "STUDENT", "MS"}, sensitive = true)
    @GetMapping("/{attemptId}/submission/files")
    @Operation(summary = "Read authorized frozen submission files",
            description = "Reads filtered textual files only from the stored immutable submission SHA. "
                    + "No repository or ref can be supplied by the caller. Responses are private and must not be cached.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Authorized filtered files from the immutable submission",
                    content = @Content(schema = @Schema(implementation = AttemptSubmissionFilesResponse.class))),
            @ApiResponse(responseCode = "409", description = "No valid, available frozen submission",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "413", description = "Submission exceeds the configured review budget",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "502", description = "Permanent upstream rejection with sanitized detail",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    public AttemptSubmissionFilesResponse files(@PathVariable String attemptId,
            @Parameter(hidden = true) Authentication authentication,
            @Parameter(hidden = true) @RequestParam java.util.Map<String, String> parameters) {
        requireNoParameters(parameters);
        var result = service.files(attemptId, authentication.getName(), CallerRoles.isStudentOnly(authentication),
                CallerRoles.isMs(authentication));
        return new AttemptSubmissionFilesResponse(result.attemptId(), result.submittedSha(),
                WorkspaceFileMapper.toResponse(result.files()));
    }

    /**
     * Reads the authorized diff of the frozen submission against its base.
     * @param attemptId the authorized attempt identifier
     * @param authentication the authenticated caller and roles
     * @param parameters the supplied query parameters, which must be empty
     * @return the authorized diff result
     */
    @RequirePermission(value = "practical-challenge.attempt.read",
            legacyRoles = {"PROFESSOR", "STUDENT", "MS"}, sensitive = true)
    @GetMapping("/{attemptId}/submission/diff")
    @Operation(summary = "Read the authorized diff of the frozen submission",
            description = "Compares the verified starting commit of the attempt repository with the immutable submission SHA "
                    + "and returns only the allowed changed files. No repository, ref or SHA can be supplied by the caller. "
                    + "Responses are private and must not be cached.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Authorized filtered diff of the immutable submission",
                    content = @Content(schema = @Schema(implementation = AttemptSubmissionDiffResponse.class))),
            @ApiResponse(responseCode = "409", description = "No valid, available frozen submission or starting commit",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "413", description = "Submission exceeds the configured review budget",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "502", description = "Permanent upstream rejection with sanitized detail",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    public AttemptSubmissionDiffResponse diff(@PathVariable String attemptId,
            @Parameter(hidden = true) Authentication authentication,
            @Parameter(hidden = true) @RequestParam java.util.Map<String, String> parameters) {
        requireNoParameters(parameters);
        var result = diffService.diff(attemptId, authentication.getName(), CallerRoles.isStudentOnly(authentication),
                CallerRoles.isMs(authentication));
        return new AttemptSubmissionDiffResponse(result.attemptId(), result.baseSha(), result.submittedSha(),
                result.truncated(), WorkspaceFileMapper.toChangeResponse(result.files()));
    }

    private static void requireNoParameters(java.util.Map<String, String> parameters) {
        if (!parameters.isEmpty()) {
            throw new ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidWorkspacePathException(
                    "Submission review does not accept query parameters");
        }
    }
}
