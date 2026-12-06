package ar.edu.utn.frc.tup.p4.assessment.review.web;

import ar.edu.utn.frc.tup.p4.assessment.review.application.ReviewAuthoringService;
import ar.edu.utn.frc.tup.p4.assessment.review.application.ReviewSessionService;
import ar.edu.utn.frc.tup.p4.assessment.review.application.ReviewTicketService;
import ar.edu.utn.frc.tup.p4.assessment.review.application.ReviewTokenService;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewArchiveNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewArchiveEntity;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewSessionStore;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewAuthoringStateResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewCommentRequest;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewCommentResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewExchangeResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewSessionStatusResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewPublishRequest;
import ar.edu.utn.frc.tup.p4.assessment.session.web.ClientIpResolver;
import ar.edu.utn.frc.tup.p4.assessment.session.web.PublicSessionController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.servlet.http.HttpServletRequest;

import lombok.RequiredArgsConstructor;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Public routes the desktop reviewer mode uses after exchanging a review code.
 *
 * <p>The review token is the only credential: the code is consumed once, and every route below
 * validates the token, its expiry and that it names the attempt or session in the path. These
 * routes never read gateway identity headers.</p>
 */
@Tag(name = "Attempt review (public)", description = "Desktop reviewer mode of a delivered attempt")
@RestController
@RequestMapping("${app.api.public-path}/review")
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class PublicReviewController {

    /** Media type of the submission archive. */
    private static final String ZIP = "application/zip";

    /** Review codes and exchanges. */
    private final ReviewSessionService sessions;

    /** Review tokens. */
    private final ReviewTokenService tokens;

    /** Sessions and archives. */
    private final ReviewSessionStore store;

    /** Review authoring. */
    private final ReviewAuthoringService authoring;

    /** Works out the source of a request. */
    private final ClientIpResolver clientIps;

    /**
     * Exchanges a review code for the review token and package.
     * @param contractVersion the contract version the app speaks, {@code MAJOR.MINOR}
     * @param ticket the signed ticket the web handed to the teacher with the code
     * @param code the one-time review code
     * @param request the HTTP request, to tell its source
     * @return the token, its expiry and the package
     */
    @Operation(summary = "Exchange a review code",
            description = "Consumes the one-time code and returns the review token, the frozen commit, the stack "
                    + "and the verified archive of the submission. The token is returned once.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Review session opened",
                    content = @Content(schema = @Schema(implementation = ReviewExchangeResponse.class))),
            @ApiResponse(responseCode = "400", description = "Unsupported contract version"),
            @ApiResponse(responseCode = "401", description = "Code unknown, used, expired or replaced"),
            @ApiResponse(responseCode = "409", description = "The delivery cannot run in the desktop reviewer mode"),
            @ApiResponse(responseCode = "413", description = "The frozen submission is too large to review"),
            @ApiResponse(responseCode = "429", description = "Too many failed exchanges from this source"),
            @ApiResponse(responseCode = "503", description = "The review environment is not available")
    })
    @PostMapping("/sessions/{code}/exchange")
    public ResponseEntity<ReviewExchangeResponse> exchange(
            @RequestHeader(value = PublicSessionController.CONTRACT_HEADER, required = false) String contractVersion,
            @RequestHeader(value = ReviewTicketService.TICKET_HEADER, required = false) String ticket,
            @PathVariable String code, HttpServletRequest request) {
        ReviewExchangeResponse response = sessions.exchange(contractVersion, clientIps.resolve(request), code,
                ticket);
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(response);
    }

    /**
     * Serves the verified archive of a review session.
     * @param reviewId the review session
     * @param authorization the review token
     * @return the ZIP
     */
    @Operation(summary = "Download the submission archive",
            description = "Serves the verified ZIP with the review token. The token must name this review session.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The submission ZIP",
                    content = @Content(mediaType = ZIP, schema = @Schema(type = "string", format = "binary"))),
            @ApiResponse(responseCode = "401", description = "Missing, unknown or expired review token"),
            @ApiResponse(responseCode = "404", description = "The archive was not built")
    })
    @GetMapping("/sessions/{reviewId}/archive")
    public ResponseEntity<byte[]> archive(@PathVariable UUID reviewId,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        tokens.authenticateForSession(authorization, reviewId);
        ReviewArchiveEntity archive = store.archiveOf(reviewId)
                .orElseThrow(ReviewArchiveNotFoundException::new);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(ZIP))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"review-" + reviewId + ".zip\"")
                .body(archive.getArchive());
    }

    /**
     * Lifecycle of the review token: expiry, extension window and whether it can be extended.
     * @param attemptId the attempt of the review
     * @param authorization the review token
     * @return the status
     */
    @Operation(summary = "Read the review session status",
            description = "Expiry of the review token, when its last-minutes extension window opens and whether "
                    + "it can be extended now. It never carries the token.")
    @GetMapping("/attempts/{attemptId}/review/session")
    public ResponseEntity<ReviewSessionStatusResponse> sessionStatus(@PathVariable String attemptId,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        ReviewSessionEntity session = tokens.authenticateForAttempt(authorization, attemptId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(sessions.status(session));
    }

    /**
     * Extends the review token by one step, only during its last minutes.
     * @param attemptId the attempt of the review
     * @param authorization the review token
     * @return the new status
     */
    @Operation(summary = "Extend the review token",
            description = "Adds one configured step to the review token during its last minutes, never beyond "
                    + "its maximum duration.")
    @PostMapping("/attempts/{attemptId}/review/session/extend")
    public ResponseEntity<ReviewSessionStatusResponse> extendSession(@PathVariable String attemptId,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        ReviewSessionEntity session = tokens.authenticateForAttempt(authorization, attemptId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(sessions.extend(session));
    }

    /**
     * Deletes the review token so a manual close cannot leave it valid until its TTL.
     * @param attemptId the attempt of the review
     * @param authorization the review token
     * @return no content
     */
    @Operation(summary = "Revoke the review token",
            description = "Deletes the token digest when the teacher closes the review manually. The review draft "
                    + "and its comments are kept.")
    @DeleteMapping("/attempts/{attemptId}/review/session")
    public ResponseEntity<Void> revokeSession(@PathVariable String attemptId,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        sessions.revoke(tokens.authenticateForAttempt(authorization, attemptId));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    /**
     * Reads the review state of an attempt.
     * @param attemptId the attempt
     * @param authorization the review token
     * @return the draft or latest round, the cases and the template diff
     */
    @Operation(summary = "Read the review state",
            description = "Draft or latest published round of the teacher, the visible correction cases and the "
                    + "diff against the template.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Review state",
                    content = @Content(schema = @Schema(implementation = ReviewAuthoringStateResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing, unknown or expired review token")
    })
    @GetMapping("/attempts/{attemptId}/review")
    public ResponseEntity<ReviewAuthoringStateResponse> state(@PathVariable String attemptId,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(authoring.state(tokens.authenticateForAttempt(authorization, attemptId)));
    }

    /**
     * Adds a line comment to the teacher's draft.
     * @param attemptId the attempt
     * @param authorization the review token
     * @param request the comment
     * @return the stored comment
     */
    @Operation(summary = "Add a review comment",
            description = "Adds a line comment, with an optional suggestion, to the teacher's draft.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Comment stored",
                    content = @Content(schema = @Schema(implementation = ReviewCommentResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid path, line range, body or suggestion"),
            @ApiResponse(responseCode = "401", description = "Missing, unknown or expired review token"),
            @ApiResponse(responseCode = "409", description = "The review can no longer be edited")
    })
    @PostMapping("/attempts/{attemptId}/review/comments")
    public ResponseEntity<ReviewCommentResponse> addComment(@PathVariable String attemptId,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody ReviewCommentRequest request) {
        ReviewSessionEntity session = tokens.authenticateForAttempt(authorization, attemptId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(authoring.addComment(session, request));
    }

    /**
     * Rewrites a comment of the teacher's draft.
     * @param attemptId the attempt
     * @param commentId the comment
     * @param authorization the review token
     * @param request the new values
     * @return the updated comment
     */
    @Operation(summary = "Edit a review comment",
            description = "Rewrites the lines, body and suggestion of a comment in the teacher's draft.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Comment updated",
                    content = @Content(schema = @Schema(implementation = ReviewCommentResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid line range, body or suggestion"),
            @ApiResponse(responseCode = "401", description = "Missing, unknown or expired review token"),
            @ApiResponse(responseCode = "404", description = "The comment is not in the draft")
    })
    @PatchMapping("/attempts/{attemptId}/review/comments/{commentId}")
    public ResponseEntity<ReviewCommentResponse> editComment(@PathVariable String attemptId,
            @PathVariable UUID commentId,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody ReviewCommentRequest request) {
        ReviewSessionEntity session = tokens.authenticateForAttempt(authorization, attemptId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(authoring.editComment(session, commentId, request));
    }

    /**
     * Removes a comment of the teacher's draft.
     * @param attemptId the attempt
     * @param commentId the comment
     * @param authorization the review token
     * @return no content
     */
    @Operation(summary = "Delete a review comment",
            description = "Removes a comment from the teacher's draft. A published round cannot be changed.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Comment removed"),
            @ApiResponse(responseCode = "401", description = "Missing, unknown or expired review token"),
            @ApiResponse(responseCode = "404", description = "The comment is not in the draft"),
            @ApiResponse(responseCode = "409", description = "The review can no longer be edited")
    })
    @DeleteMapping("/attempts/{attemptId}/review/comments/{commentId}")
    public ResponseEntity<Void> deleteComment(@PathVariable String attemptId, @PathVariable UUID commentId,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        ReviewSessionEntity session = tokens.authenticateForAttempt(authorization, attemptId);
        authoring.deleteComment(session, commentId);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    /**
     * Saves the closing summary in the teacher's draft. It never publishes the round.
     * @param attemptId the attempt
     * @param authorization the review token
     * @param request the optional summary
     * @return the saved draft state
     */
    @Operation(summary = "Save the review draft",
            description = "Saves the closing summary in the teacher's draft. It never publishes: the web, with "
                    + "the teacher's session, publishes the round.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Draft saved",
                    content = @Content(schema = @Schema(implementation = ReviewAuthoringStateResponse.class))),
            @ApiResponse(responseCode = "401", description = "Missing, unknown or expired review token"),
            @ApiResponse(responseCode = "409", description = "The draft was already published; reload before saving")
    })
    @PostMapping("/attempts/{attemptId}/review/draft")
    public ResponseEntity<ReviewAuthoringStateResponse> saveDraft(@PathVariable String attemptId,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody(required = false) ReviewPublishRequest request) {
        ReviewSessionEntity session = tokens.authenticateForAttempt(authorization, attemptId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(authoring.saveDraft(session, request == null ? null : request.summary()));
    }
}
