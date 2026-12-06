package ar.edu.utn.frc.tup.p4.shared.integration.practical.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * One stored Tema 05 correction read by its identifier (#316). Only the members the student
 * review shows are mapped; the content commit Tema 05 reserves for the challenge author is not.
 *
 * @param correctionId correction identifier
 * @param attemptId attempt the correction belongs to
 * @param status technical correction status
 * @param verdict technical pass/fail reading, not the academic verdict
 * @param quality technical score 0-100, not the academic grade
 * @param reason why the correction was not a plain success, or null
 * @param feedback plain feedback lines, or null
 * @param feedbackItems structured feedback, or null
 * @param dimensions weighted dimensions with their student-safe evidence, owned by Tema 05
 * @param rubric rubric the correction was scored with, owned by Tema 05, or null
 * @param submittedSha evaluated commit, or null
 * @param evaluatedAt creation instant of the correction
 * @param gradingPlan optional grading plan projection with localized deterministic item texts, or null
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record PracticalCorrectionDetailResponse(
        @JsonProperty("correction_id")
        String correctionId,
        @JsonProperty("attempt_id")
        String attemptId,
        @JsonProperty("status")
        String status,
        @JsonProperty("verdict")
        String verdict,
        @JsonProperty("quality")
        BigDecimal quality,
        @JsonProperty("reason")
        String reason,
        @JsonProperty("feedback")
        List<String> feedback,
        @JsonProperty("feedback_items")
        List<PracticalFeedbackItemResponse> feedbackItems,
        @JsonProperty("dimensions")
        JsonNode dimensions,
        @JsonProperty("rubric")
        JsonNode rubric,
        @JsonProperty("submitted_sha")
        String submittedSha,
        @JsonProperty("evaluated_at")
        Instant evaluatedAt,
        @JsonProperty("grading_plan")
        JsonNode gradingPlan) {
}
