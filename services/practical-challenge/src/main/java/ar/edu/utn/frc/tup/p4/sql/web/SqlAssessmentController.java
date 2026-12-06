package ar.edu.utn.frc.tup.p4.sql.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.sql.git.SqlGitAttemptService;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlGitAttemptViewResponse;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlRunResponse;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlRunScriptRequest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * SQL attempts solved in the desktop app, whose answer is a file of the student repository: the exercise and the
 * trial runs. They are authenticated with the assessment token of the attempt, never with a user token: the
 * identity filter checks that the attempt of the path is the one of the session. The answer is saved with Git and
 * submitted with {@code POST /assessment/attempts/{id}/submit}.
 */
@RestController
@RequestMapping("${app.api.private-path}/assessment/attempts/{attemptId}/sql")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class SqlAssessmentController {

    /**
     * Response code of a successful operation, for the API docs.
     */
    private static final String OK = "200";

    /**
     * Description of a successful operation, for the API docs.
     */
    private static final String SUCCESSFUL = "Successful operation";

    /**
     * Response code of a caller that cannot act on the attempt.
     */
    private static final String FORBIDDEN = "403";

    /**
     * SQL attempt use cases for the desktop.
     */
    private final SqlGitAttemptService service;

    /**
     * Reads the exercise of an SQL attempt answered in Git.
     * @param attemptId the attempt of the path
     * @param principal the session of the desktop, set by the identity filter
     * @return the statement, kind, schema, visible dataset and tables, the answer path and the limits
     */
    @Operation(summary = "Read an SQL attempt answered in Git",
            description = "Returns the public view of the exercise: statement, kind, schema, visible dataset and "
                    + "tables, starter text, the answer_path of the file to edit and the limits. It never returns "
                    + "the reference, the verification query or the hidden datasets, and it has no script or "
                    + "revision: the answer is the file of the repository. Needs the assessment token of the "
                    + "attempt with the git scope")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = SUCCESSFUL,
                    content = @Content(schema = @Schema(implementation = SqlGitAttemptViewResponse.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = "The token is not the one of this attempt",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "409", description = "The attempt keeps its answer in the browser",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "422", description = "The SQL challenges are switched off",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping
    public ResponseEntity<SqlGitAttemptViewResponse> view(@PathVariable String attemptId,
            @RequestAttribute(SessionPrincipal.ATTRIBUTE) SessionPrincipal principal) {
        return noStore(service.view(attemptId, principal.studentId()));
    }

    /**
     * Runs the text of the editor on the visible dataset.
     * @param attemptId the attempt of the path
     * @param request the script to try
     * @param principal the session of the desktop, set by the identity filter
     * @return the rows it returned or why it produced none
     */
    @Operation(summary = "Try an SQL script",
            description = "Runs the script on a fresh database with the visible dataset and returns the columns and "
                    + "rows (at most 200), or a sanitized error. A script that fails is answered with 200 and "
                    + "status ERROR. Nothing is stored and it does not count as a submission. It shares the limits "
                    + "and the rate limit of the browser flow")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = SUCCESSFUL,
                    content = @Content(schema = @Schema(implementation = SqlRunResponse.class))),
            @ApiResponse(responseCode = "400", description = "The request has no script",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = "The token is not the one of this attempt",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "409", description = "Attempt frozen or deadline passed",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "422", description = "The SQL challenges are switched off",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "429", description = "Too many runs; see Retry-After",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "503", description = "No capacity to run scripts now; the file is untouched",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping("/run")
    public ResponseEntity<SqlRunResponse> run(@PathVariable String attemptId,
            @Valid @RequestBody SqlRunScriptRequest request,
            @RequestAttribute(SessionPrincipal.ATTRIBUTE) SessionPrincipal principal) {
        return noStore(service.run(attemptId, principal.studentId(), request.sql()));
    }

    /**
     * Cancels the visible trials of the attempt.
     * @param attemptId the attempt of the path
     * @param principal the session of the desktop, set by the identity filter
     * @return an idempotent acknowledgment
     */
    @Operation(summary = "Cancel the trial runs",
            description = "Stops only the trial work of this attempt. Idempotent: it answers 204 whether or not "
                    + "something was running")
    @PostMapping("/cancel")
    public ResponseEntity<Void> cancel(@PathVariable String attemptId,
            @RequestAttribute(SessionPrincipal.ATTRIBUTE) SessionPrincipal principal) {
        service.cancel(attemptId, principal.studentId());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    // The private views of the student are never cached.
    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
