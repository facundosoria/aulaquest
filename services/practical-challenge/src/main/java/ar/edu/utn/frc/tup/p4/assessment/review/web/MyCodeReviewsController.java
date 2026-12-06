package ar.edu.utn.frc.tup.p4.assessment.review.web;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceAttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.MyCodeReviewsResponse;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptOwnership;

import lombok.RequiredArgsConstructor;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The published code review of an attempt, read by the student who owns it.
 *
 * <p>Read only. The student sees the rounds the professor published on their own code and never a
 * draft. A foreign or unknown attempt answers the same 404: the caller is never told whether the
 * attempt exists, so the response cannot be used to probe other students' attempt ids. The
 * teacher routes keep their own authorization in {@link CodeReviewController}.
 */
@RestController
@RequestMapping("${app.api.private-path}/attempts/{attemptId}/code-reviews")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class MyCodeReviewsController {

    /** Use case of the published rounds. */
    private final AttemptCodeReviewService codeReviews;

    /** Attempts, to resolve the owner. */
    private final AttemptJpaRepository attempts;

    /** Staged organization isolation, applied before reading published content. */
    private final OrganizationAccess organizationAccess;

    /**
     * Reads the published rounds of the caller's own attempt.
     * @param attemptId the attempt
     * @param callerId the caller from the gateway
     * @return the published rounds, newest first; an empty list when none has been published
     */
    @Operation(summary = "Read the published code review of my attempt",
            description = "Returns only the rounds the professor published, newest first, each with its comments. "
                    + "Drafts are never included. An attempt that is not the caller's answers 404, the same as an "
                    + "attempt that does not exist.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Published rounds, possibly an empty list"),
        @ApiResponse(responseCode = "401", description = "Missing gateway identity"),
        @ApiResponse(responseCode = "404", description = "The attempt does not exist or is not the caller's")
    })
    @GetMapping
    public ResponseEntity<MyCodeReviewsResponse> published(@PathVariable String attemptId,
            @RequestHeader(IdentityHeaders.USER_ID) @Parameter(hidden = true) String callerId) {
        AttemptEntity attempt = attempts.findById(attemptId)
                .orElseThrow(() -> organizationAccess.missingResource(new EvidenceAttemptNotFoundException(attemptId)));
        organizationAccess.requireAttempt(attempt);
        if (!AttemptOwnership.isOwner(attempt, callerId)) {
            throw organizationAccess.missingResource(new EvidenceAttemptNotFoundException(attemptId));
        }
        return ResponseEntity.ok(MyCodeReviewsResponse.from(
                codeReviews.published(attemptId), codeReviews.publishedSummaries(attemptId)));
    }
}
