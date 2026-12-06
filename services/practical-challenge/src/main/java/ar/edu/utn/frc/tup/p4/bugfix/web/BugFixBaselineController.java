package ar.edu.utn.frc.tup.p4.bugfix.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewService;
import ar.edu.utn.frc.tup.p4.bugfix.web.dto.BugFixPreviewRequest;
import ar.edu.utn.frc.tup.p4.bugfix.web.dto.BugFixPreviewResponse;
import ar.edu.utn.frc.tup.p4.bugfix.web.dto.BugFixBaselineResponse;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The run of the hidden tests against the original code of a bug-fixing
 * challenge, for the professor who created it.
 */
@RestController
@RequestMapping("${app.api.private-path}/challenges/{challengeId}/bug-fix-baseline")
@RequirePerson
@RequirePermission(value = "practical-challenge.bugfix-baseline.read", legacyRoles = {"PROFESSOR"})
@RequiredArgsConstructor
public class BugFixBaselineController {

    /** Status code of a caller that is not the creator. */
    private static final String FORBIDDEN = "403";

    /** Description of a caller that is not the creator. */
    private static final String FORBIDDEN_DESCRIPTION = "The caller is not the creator of the challenge";

    /** Status code of a conflict. */
    private static final String CONFLICT = "409";

    /** Owns the runs against the original code. */
    private final BugFixBaselineService service;

    /** Persistent editor preview runs. */
    private final BugFixPreviewService previews;

    /**
     * The last run of the challenge.
     * @param challengeId the challenge
     * @param callerId the calling professor
     * @return the run
     */
    @Operation(summary = "Read the run of the tests against the original code",
            description = "Returns the last run of the hidden tests against the original, buggy code of a "
                    + "bug-fixing challenge: the tests that fail there are the ones the student must make pass. "
                    + "Attempts start only when it is READY. Requires the PROFESSOR role and the ownership")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Successful operation",
                    content = @Content(schema = @Schema(implementation = BugFixBaselineResponse.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = FORBIDDEN_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "The challenge does not exist or was never run",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = "The challenge is not a bug-fixing challenge",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping
    public ResponseEntity<BugFixBaselineResponse> latest(@PathVariable String challengeId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(BugFixBaselineResponse.from(service.latest(challengeId, callerId)));
    }

    /**
     * Runs the tests against the original code again.
     * @param challengeId the challenge
     * @param callerId the calling professor
     * @return the new run, pending
     */
    @Operation(summary = "Run the tests against the original code again",
            description = "Requests a new run for the current template and tests commits, whatever the state of "
                    + "the last one. A run is also requested by itself each time the template is saved. Requires "
                    + "the PROFESSOR role and the ownership")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "202", description = "The run was requested",
                    content = @Content(schema = @Schema(implementation = BugFixBaselineResponse.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = FORBIDDEN_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "The challenge does not exist",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT,
                    description = "Not a bug-fixing challenge, or its template was never saved",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.bugfix-baseline.write", legacyRoles = {"PROFESSOR"})
    @PostMapping("/runs")
    public ResponseEntity<BugFixBaselineResponse> rerun(@PathVariable String challengeId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).cacheControl(CacheControl.noStore())
                .body(BugFixBaselineResponse.from(service.rerun(challengeId, callerId)));
    }

    /**
     * Requests an authorized run of the current editor files.
     * @param challengeId challenge being authored
     * @param callerId authenticated teacher identifier
     * @param request authenticated gateway request
     * @return the preview result
     */
    @Operation(summary = "Run tests against the current editor draft",
            description = "Accepts the current files without saving them. With test_source=saved (default) only Java sources "
                    + "are sent and the private tests come from the saved tests commit. With test_source=draft the files are the "
                    + "complete draft: sources, visible tests, private tests under tests/ and tests/grading.yml, all executed "
                    + "from the submitted snapshot. The result is separate from the official baseline and does not change "
                    + "attempt readiness.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "202", description = "Preview accepted"),
            @ApiResponse(responseCode = "400", description = "Unsafe, oversized, incomplete files or invalid grading"),
            @ApiResponse(responseCode = "403", description = FORBIDDEN_DESCRIPTION),
            @ApiResponse(responseCode = "409", description = "Challenge is not Java bug-fixing"),
            @ApiResponse(responseCode = "503", description = "Sandbox grading validation is unavailable")
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.bugfix-baseline.write", legacyRoles = {"PROFESSOR"})
    @PostMapping("/previews")
    public ResponseEntity<BugFixPreviewResponse> preview(@PathVariable String challengeId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @jakarta.validation.Valid @RequestBody BugFixPreviewRequest request) {
        var files = request.files().stream().map(file -> new WorkspaceFile(file.path(), file.content())).toList();
        return ResponseEntity.status(HttpStatus.ACCEPTED).cacheControl(CacheControl.noStore())
                .body(BugFixPreviewResponse.from(previews.request(challengeId, callerId, files, request.testSource(), null)));
    }

    /**
     * Returns the preview status projection.
     * @param challengeId challenge being authored
     * @param previewId stable preview identifier
     * @param callerId authenticated teacher identifier
     * @return the preview status result
     */
    @Operation(summary = "Read an editor draft test preview")
    @GetMapping("/previews/{previewId}")
    public ResponseEntity<BugFixPreviewResponse> previewStatus(@PathVariable String challengeId,
            @PathVariable String previewId, @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(BugFixPreviewResponse.from(previews.get(challengeId, previewId, callerId)));
    }
}
