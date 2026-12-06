package ar.edu.utn.frc.tup.p4.inline.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptService;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAnswerRequest;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAnswerSavedResponse;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAttemptViewResponse;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineResultResponse;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineReviewResponse;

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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Inline attempts, solved in the browser: bug hunting (locate the bugs) and
 * code completion (option blanks). The answer key only leaves the service in
 * the teacher review, never towards the student.
 */
@RestController
@RequestMapping("${app.api.private-path}/attempts")
@RequiredArgsConstructor
public class InlineAttemptController {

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
     * Response code of a conflict, for the API docs.
     */
    private static final String CONFLICT = "409";

    /**
     * Description of a caller that does not own the attempt, for the API docs.
     */
    private static final String NOT_OWNER = "The caller is not the owner of the attempt";

    /** Legacy role accepted while authorization is off or in shadow mode. */
    private static final String STUDENT_ROLE = "STUDENT";

    /**
     * Inline attempt use cases.
     */
    private final InlineAttemptService service;

    /**
     * Reads what the student needs to solve an inline attempt.
     * @param attemptId the attempt id
     * @param callerId the id of the calling student, from the gateway header
     * @return the code, the blanks and the stored answer
     */
    @Operation(summary = "Read an inline attempt",
            description = "Returns the code (with numbered placeholders for blanks), the blanks with their "
                    + "options in the order of this attempt and the stored answer. Never returns the answer "
                    + "key. Requires the STUDENT role and the ownership of the attempt")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = SUCCESSFUL,
                    content = @Content(schema = @Schema(implementation = InlineAttemptViewResponse.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = NOT_OWNER,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "The attempt does not exist",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = "The attempt is not solved in the browser",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.my-attempt.read", legacyRoles = {STUDENT_ROLE})
    @GetMapping("/{attemptId}/inline")
    public InlineAttemptViewResponse view(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return service.view(attemptId, callerId);
    }

    /**
     * Autosaves the whole answer of an inline attempt.
     * @param attemptId the attempt id
     * @param request the answer and the revision it was edited from
     * @param callerId the id of the calling student, from the gateway header
     * @return the new revision
     */
    @Operation(summary = "Autosave the answer of an inline attempt",
            description = "Stores the whole answer. The revision must be the current one; a save made from "
                    + "another copy answers 409 stale-answer. Requires the STUDENT role")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = SUCCESSFUL,
                    content = @Content(schema = @Schema(implementation = InlineAnswerSavedResponse.class))),
            @ApiResponse(responseCode = "400", description = "The answer does not fit the challenge",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = NOT_OWNER,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = "Stale revision, frozen attempt or deadline passed",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.attempt.write", legacyRoles = {STUDENT_ROLE})
    @PutMapping("/{attemptId}/answer")
    public InlineAnswerSavedResponse saveAnswer(@PathVariable String attemptId,
            @Valid @RequestBody InlineAnswerRequest request,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return service.saveAnswer(attemptId, callerId, request);
    }

    /**
     * Submits an inline attempt with its stored answer and grades it.
     * @param attemptId the attempt id
     * @param callerId the id of the calling student, from the gateway header
     * @return the result of the attempt
     */
    @Operation(summary = "Submit an inline attempt",
            description = "Freezes the attempt with its stored answer, grades it by rules and announces the "
                    + "quality to Motor. An attempt can only be submitted once. Requires the STUDENT role")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = SUCCESSFUL,
                    content = @Content(schema = @Schema(implementation = InlineResultResponse.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = NOT_OWNER,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = "The attempt was already submitted",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.attempt.write", legacyRoles = {STUDENT_ROLE})
    @PostMapping("/{attemptId}/answer/submit")
    public InlineResultResponse submit(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return service.submit(attemptId, callerId);
    }

    /**
     * Reads the result of an inline attempt.
     * @param attemptId the attempt id
     * @param callerId the id of the caller, from the gateway header
     * @return the quality and the verdict of each item
     */
    @Operation(summary = "Read the result of an inline attempt",
            description = "Returns the quality and the verdict of each item, never the answer key. "
                    + "Available to the student who owns the attempt and to the creator of the challenge")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = SUCCESSFUL,
                    content = @Content(schema = @Schema(implementation = InlineResultResponse.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = "The caller cannot read this attempt",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.correction.read", legacyRoles = {"STUDENT", "PROFESSOR"})
    @GetMapping("/{attemptId}/inline/result")
    public InlineResultResponse result(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return service.result(attemptId, callerId);
    }

    /**
     * Reads the answer of an inline attempt next to its answer key, for a teacher.
     * @param attemptId the attempt id
     * @param callerId the id of the calling teacher, from the gateway header
     * @return the answer, the key and the verdict of every marked range and blank
     */
    @Operation(summary = "Review the answer of an inline attempt",
            description = "Returns the answer of the student next to the answer key: each marked range and each "
                    + "blank with whether it is right, and the bugs or the expected text of the key. Available to "
                    + "an active teacher of the cohort of the attempt and, without a cohort, to the creator of the "
                    + "challenge; never to the student, since it carries the answer key")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = SUCCESSFUL,
                    content = @Content(schema = @Schema(implementation = InlineReviewResponse.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = "The caller cannot review this attempt",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = "The attempt is not solved in the browser",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.code-review.read", legacyRoles = {"PROFESSOR"})
    @GetMapping("/{attemptId}/inline/review")
    public InlineReviewResponse review(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return service.review(attemptId, callerId);
    }

    /**
     * Retries a pending SQL correction after Sandbox recovers.
     * @param attemptId the submitted attempt
     * @param callerId the owner of the attempt
     * @return the current result, still pending if Sandbox is unavailable
     */
    @Operation(summary = "Retry a pending SQL correction",
            description = "Grades the frozen answer of a submitted SQL attempt whose correction is still pending. "
                    + "Only the student who owns the attempt can retry; an attempt that is not a submitted SQL "
                    + "answer with pending correction answers 409. The bounded sweeper also retries these "
                    + "corrections automatically. Never returns the answer key")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = SUCCESSFUL,
                    content = @Content(schema = @Schema(implementation = InlineResultResponse.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = NOT_OWNER,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "The attempt does not exist",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = "The attempt is not awaiting an SQL correction",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.attempt.write", legacyRoles = {STUDENT_ROLE})
    @PostMapping("/{attemptId}/inline/retry-correction")
    public InlineResultResponse retrySqlCorrection(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return service.retrySqlCorrection(attemptId, callerId);
    }
}
