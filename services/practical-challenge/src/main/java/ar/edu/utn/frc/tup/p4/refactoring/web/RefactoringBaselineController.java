package ar.edu.utn.frc.tup.p4.refactoring.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineService;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewService;
import ar.edu.utn.frc.tup.p4.refactoring.web.dto.RefactoringBaselineResponse;
import ar.edu.utn.frc.tup.p4.refactoring.web.dto.RefactoringPreviewRequest;
import ar.edu.utn.frc.tup.p4.refactoring.web.dto.RefactoringPreviewResponse;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The baseline run and the editor previews of a refactoring challenge, for the
 * professor who created it.
 */
@RestController
@RequestMapping("${app.api.private-path}/challenges/{challengeId}/refactoring-baseline")
@RequirePerson
@RequirePermission(value = "practical-challenge.refactoring-baseline.read", legacyRoles = {"PROFESSOR"})
@RequiredArgsConstructor
public class RefactoringBaselineController {

    /** Status code of a caller that is not the creator. */
    private static final String FORBIDDEN = "403";

    /** Status code of a conflict. */
    private static final String CONFLICT = "409";

    /** Shared description of a caller that is not the challenge creator. */
    private static final String NOT_CREATOR = "The caller is not the creator";

    /** Owns the runs against the starter. */
    private final RefactoringBaselineService service;

    /** Persistent editor preview runs. */
    private final RefactoringPreviewService previews;

    /**
     * The last run of the challenge.
     * @param challengeId the challenge
     * @param callerId the calling professor
     * @return the run
     */
    @Operation(summary = "Read the baseline of a refactoring challenge",
            description = "Returns the last run of the hidden regression suite and the static analyzer against "
                    + "the starter. Attempts start only when it is READY. Requires the PROFESSOR role and ownership")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Successful operation",
                    content = @Content(schema = @Schema(implementation = RefactoringBaselineResponse.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = NOT_CREATOR,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "The challenge does not exist or was never run",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = "The challenge is not a refactoring challenge",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping
    public ResponseEntity<RefactoringBaselineResponse> latest(@PathVariable String challengeId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(RefactoringBaselineResponse.from(service.latest(challengeId, callerId)));
    }

    /**
     * Runs the baseline again.
     * @param challengeId the challenge
     * @param callerId the calling professor
     * @return the new run, pending
     */
    @Operation(summary = "Run the refactoring baseline again",
            description = "Requests a new run for the current template and tests commits, whatever the state of "
                    + "the last one. A run is also requested each time the template is saved.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "202", description = "The run was requested",
                    content = @Content(schema = @Schema(implementation = RefactoringBaselineResponse.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = NOT_CREATOR,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "The challenge does not exist",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = "Not a refactoring challenge, or no saved template",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.refactoring-baseline.write", legacyRoles = {"PROFESSOR"})
    @PostMapping("/runs")
    public ResponseEntity<RefactoringBaselineResponse> rerun(@PathVariable String challengeId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).cacheControl(CacheControl.noStore())
                .body(RefactoringBaselineResponse.from(service.rerun(challengeId, callerId)));
    }

    /**
     * Requests an authorized run of the current editor files.
     * @param challengeId challenge being authored
     * @param callerId authenticated teacher identifier
     * @param request the editor files
     * @return the preview
     */
    @Operation(summary = "Run hidden tests against the current editor draft",
            description = "Accepts the current source files of the challenge language without saving them. The "
                    + "result is separate from the official baseline and does not change attempt readiness.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "202", description = "Preview accepted"),
            @ApiResponse(responseCode = "400", description = "Unsafe, oversized or invalid file set"),
            @ApiResponse(responseCode = FORBIDDEN, description = NOT_CREATOR),
            @ApiResponse(responseCode = CONFLICT, description = "Challenge is not a supported refactoring challenge")
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.refactoring-baseline.write", legacyRoles = {"PROFESSOR"})
    @PostMapping("/previews")
    public ResponseEntity<RefactoringPreviewResponse> preview(@PathVariable String challengeId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId,
            @jakarta.validation.Valid @RequestBody RefactoringPreviewRequest request) {
        var files = request.files().stream().map(file -> new WorkspaceFile(file.path(), file.content())).toList();
        return ResponseEntity.status(HttpStatus.ACCEPTED).cacheControl(CacheControl.noStore())
                .body(RefactoringPreviewResponse.from(previews.request(challengeId, callerId, files, request.effectiveTestSource())));
    }

    /**
     * Returns the preview status projection.
     * @param challengeId challenge being authored
     * @param previewId stable preview identifier
     * @param callerId authenticated teacher identifier
     * @return the preview status
     */
    @Operation(summary = "Read an editor draft preview")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Successful operation",
                    content = @Content(schema = @Schema(implementation = RefactoringPreviewResponse.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = NOT_CREATOR,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "The preview does not exist",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = "The challenge is not a refactoring challenge",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/previews/{previewId}")
    public ResponseEntity<RefactoringPreviewResponse> previewStatus(@PathVariable String challengeId,
            @PathVariable String previewId, @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(RefactoringPreviewResponse.from(previews.get(challengeId, previewId, callerId)));
    }
}
