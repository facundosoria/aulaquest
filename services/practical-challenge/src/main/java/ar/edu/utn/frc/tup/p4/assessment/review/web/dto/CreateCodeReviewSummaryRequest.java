package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.UUID;

/**
 * Request to create a summary grouping published comments of an attempt.
 *
 * @param title optional short title, up to 120 characters
 * @param body summary text, 1..5000 characters
 * @param commentIds ordered list of 1..50 published, non-retracted comment identifiers
 */
@SuppressWarnings("PMD.CommentSize")
public record CreateCodeReviewSummaryRequest(String title, String body,
        @JsonProperty("comment_ids") List<UUID> commentIds) {
}
