package ar.edu.utn.frc.tup.p4.sql.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.sql.application.SqlAttemptService;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlAttemptViewResponse;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlRunResponse;
import org.springframework.http.ResponseEntity;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlRunScriptRequest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * SQL attempts, solved in the browser: the exercise and the trial runs. The
 * answer is saved, submitted and graded with the inline endpoints
 * ({@code PUT /answer}, {@code POST /answer/submit}, {@code GET /inline/result}).
 */
@RestController
@RequestMapping("${app.api.private-path}/attempts")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class SqlAttemptController {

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
     * SQL attempt use cases.
     */
    private final SqlAttemptService service;

    /**
     * Reads the exercise of an SQL attempt.
     * @param attemptId the attempt id
     * @param callerId the id of the calling student, from the gateway header
     * @return the statement, kind, schema, visible dataset and saved script
     */
    @Operation(summary = "Read an SQL attempt",
            description = "Returns the statement, the kind of exercise (QUERY, DML or DDL), the schema, the visible "
                    + "dataset, the visible tables (columns, keys, nullability, references and the first 50 rows of "
                    + "each, read from a database built with the visible dataset only), the starter text, the last "
                    + "saved script with its revision and the limits. Never "
                    + "returns the reference, the verification query or the hidden datasets. Requires the STUDENT "
                    + "role and the ownership of the attempt. Answers 422 unsupported-language while app.sql.enabled "
                    + "is off")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = SUCCESSFUL,
                    content = @Content(schema = @Schema(implementation = SqlAttemptViewResponse.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = "The caller is not the owner of the attempt",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "The attempt does not exist",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "409", description = "The attempt is not an SQL attempt",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "422", description = "The SQL challenges are switched off",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.my-attempt.read", legacyRoles = {"STUDENT"})
    @GetMapping("/{attemptId}/sql")
    public SqlAttemptViewResponse view(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return service.view(attemptId, callerId);
    }

    /**
     * Runs a script on the visible dataset.
     * @param attemptId the attempt id
     * @param request the script to try
     * @param callerId the id of the calling student, from the gateway header
     * @return the rows it returned or why it produced none
     */
    @Operation(summary = "Try an SQL script",
            description = "Runs the script on a fresh in-memory database with the visible dataset and returns the "
                    + "columns and the rows (at most 200), or a sanitized error with a stable code, its params and, "
                    + "when it can be told, the position in the script. A script that fails is answered "
                    + "with 200 and status ERROR. For data and definition exercises the result is the state the "
                    + "script leaves. Nothing is stored and it does not count as a submission. At most 30 runs per "
                    + "minute per student. Requires the STUDENT role")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = SUCCESSFUL,
                    content = @Content(schema = @Schema(implementation = SqlRunResponse.class))),
            @ApiResponse(responseCode = "400", description = "The request has no script",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = "The caller is not the owner of the attempt",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "409", description = "Attempt frozen or deadline passed",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "422", description = "The SQL challenges are switched off",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "429", description = "Too many runs; see Retry-After",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "503", description = "No capacity to run scripts now; try again",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.attempt.write", legacyRoles = {"STUDENT"})
    @PostMapping("/{attemptId}/sql/run")
    public SqlRunResponse run(@PathVariable String attemptId, @Valid @RequestBody SqlRunScriptRequest request,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return service.run(attemptId, callerId, request.sql());
    }

    /** Cancels visible trials without affecting an official correction.
     * @param attemptId attempt identity
     * @param callerId authenticated student
     * @return idempotent acknowledgment
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.attempt.write", legacyRoles = {"STUDENT"})
    @PostMapping("/{attemptId}/sql/cancel")
    public ResponseEntity<Void> cancel(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        service.cancel(attemptId, callerId);
        return ResponseEntity.noContent().build();
    }
}
