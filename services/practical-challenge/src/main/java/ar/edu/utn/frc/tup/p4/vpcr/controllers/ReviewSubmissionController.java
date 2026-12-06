package ar.edu.utn.frc.tup.p4.vpcr.controllers;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewCommentResponse;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewSubmissionRequest;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewSubmissionResponse;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionGradeEntity;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import ar.edu.utn.frc.tup.p4.vpcr.services.ReviewSubmissionOutcome;
import ar.edu.utn.frc.tup.p4.vpcr.services.ReviewSubmissionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.stream.Collectors;

/** HTTP endpoints for a student's one-shot VPCR submission. */
@RestController
@RequiredArgsConstructor
@RequestMapping("${app.api.private-path}/attempts/{attempt_id}/review-submission")
public class ReviewSubmissionController {
    /** Application service for authenticated review submission. */
    private final ReviewSubmissionService service;

    /** Submits the authenticated student's review.
     * @param attemptId attempt identifier
     * @param request submission payload
     * @param idempotencyKey optional replay key
     * @param authentication authenticated student
     * @return submission response
     */
    @Operation(summary = "Submit a virtual peer code review",
            description = "Stores the student's single immutable review. An identical retry returns the stored "
                    + "submission; different content is refused with a conflict")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Review submitted",
                    content = @Content(schema = @Schema(implementation = ReviewSubmissionResponse.class))),
            @ApiResponse(responseCode = "200", description = "Identical review replayed",
                    content = @Content(schema = @Schema(implementation = ReviewSubmissionResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid review content",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Attempt not found or not visible",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "409", description = "A different review was already submitted",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.attempt.write", legacyRoles = {"STUDENT"})
    @PostMapping
    public ResponseEntity<ReviewSubmissionResponse> submit(
            @PathVariable("attempt_id") String attemptId,
            @RequestBody ReviewSubmissionRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            Authentication authentication) {
        if (request == null) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_SUBMISSION_INVALID,
                    "Review submission body is required");
        }
        request.setAttemptId(attemptId);
        request.setIdempotencyKey(idempotencyKey);
        ReviewSubmissionOutcome outcome = service.submitReview(request, authentication.getName());
        return response(outcome.submission(), outcome.grade(),
                outcome.replay() ? HttpStatus.OK : HttpStatus.CREATED);
    }

    /** Converts a submission entity and its grade to the wire response.
     * @param entity persisted submission
     * @param grade stored grade, or null when the submission has none
     * @param status HTTP status
     * @return wire response
     */
    private ResponseEntity<ReviewSubmissionResponse> response(ReviewSubmissionEntity entity,
            ReviewSubmissionGradeEntity grade, HttpStatus status) {
        return ResponseEntity.status(status).body(ReviewSubmissionResponse.builder()
                .id(entity.getId())
                .submissionId(entity.getId())
                .attemptId(entity.getAttemptId())
                .summary(entity.getSummary())
                .decision(entity.getDecision())
                .submittedAt(entity.getSubmittedAt())
                .comments(entity.getComments() == null ? List.of() : entity.getComments().stream()
                        .map(comment -> new ReviewCommentResponse(comment.getId(),
                                comment.getPosition() == null ? 0 : comment.getPosition(),
                                comment.getFilePath(), comment.getTargetType(),
                                comment.getStartLine(), comment.getEndLine(), comment.getSide(), comment.getPrPart(),
                                comment.getBranchRole(), comment.getSeverity(), comment.getBody(),
                                comment.getSuggestedFix()))
                        .collect(Collectors.toList()))
                .grade(grade == null ? null : new ReviewSubmissionResponse.Grade(
                        grade.getQuality(), grade.getSource(), grade.getGradedAt()))
                .status(entity.getStatus() == null ? "SUBMITTED" : entity.getStatus())
                .build());
    }

    /** Reads the authenticated student's own submission.
     * @param attemptId attempt identifier
     * @param authentication authenticated student
     * @return own submission or not found
     */
    @Operation(summary = "Read the student's virtual peer code review submission")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Stored submission",
                    content = @Content(schema = @Schema(implementation = ReviewSubmissionResponse.class))),
            @ApiResponse(responseCode = "404", description = "Submission not found or not visible",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.attempt.read", legacyRoles = {"STUDENT"})
    @GetMapping
    public ResponseEntity<ReviewSubmissionResponse> get(@PathVariable("attempt_id") String attemptId,
            Authentication authentication) {
        String callerId = authentication.getName();
        return service.findByAttemptId(attemptId, callerId)
                .map(entity -> response(entity, service.findGradeForStudent(attemptId, callerId).orElse(null),
                        HttpStatus.OK))
                .orElseThrow(() -> new VpcrValidationException(
                        PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND,
                        "Review submission not found"));
    }

    /** Reads the authenticated teacher's view of a student's VPCR submission.
     * Available to an active teacher of the attempt's course, or to the challenge
     * creator when the challenge has no cohort. Never available to the student.
     * @param attemptId attempt identifier
     * @param authentication authenticated teacher
     * @return own submission or not found
     */
    @Operation(summary = "Read a student's virtual peer code review submission (teacher)",
            description = "Returns the student's submission for a teacher of the course or the "
                    + "challenge creator. The student is not admitted on this endpoint.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Stored submission",
                    content = @Content(schema = @Schema(implementation = ReviewSubmissionResponse.class))),
            @ApiResponse(responseCode = "403", description = "The caller is not a teacher of the course",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "Submission not found or not visible",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.code-review.read", legacyRoles = {"PROFESSOR"})
    @GetMapping("/review")
    public ResponseEntity<ReviewSubmissionResponse> review(
            @PathVariable("attempt_id") String attemptId, Authentication authentication) {
        String callerId = authentication.getName();
        return service.findByAttemptIdForTeacher(attemptId, callerId)
                .map(entity -> response(entity, service.findGradeForTeacher(attemptId, callerId).orElse(null),
                        HttpStatus.OK))
                .orElseThrow(() -> new VpcrValidationException(
                        PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND,
                        "Review submission not found"));
    }
}
