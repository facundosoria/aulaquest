package ar.edu.utn.frc.tup.p4.assessment.regrade.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * Asks for a re-correction of an attempt with the suggestions of one published review.
 *
 * @param codeReviewId the published review whose suggestions are applied
 */
@SuppressWarnings("PMD.CommentSize")
public record CreateRegradeRequest(@JsonProperty("code_review_id") UUID codeReviewId) {
}
