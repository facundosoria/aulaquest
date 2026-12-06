package ar.edu.utn.frc.tup.p4.community.stats.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Activity indicators of a cohort community. A value that cannot be computed is
 * {@code null}, never zero; {@code status} says why.
 *
 * @param cohortId cohort measured
 * @param status OK, NO_DATA (the community has no visible post) or INSUFFICIENT_SAMPLE (the median is withheld)
 * @param generatedAt instant the figures were computed, UTC
 * @param posts visible posts
 * @param questionsUnanswered visible questions without a visible answer
 * @param answersValidatedByTeacher visible answers with the teacher seal
 * @param openReports reports waiting for a moderator
 * @param activeParticipants7d distinct people who posted, answered or commented in the last 7 days
 * @param medianFirstResponseSeconds median seconds from a question to its first answer
 * @param questionsResolvedPct percentage (0-100, one decimal) of visible questions with a visible accepted
 *        answer; null when the community has no visible question
 */
// One @param per record component exceeds the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record CohortStatsResponse(
        @JsonProperty("cohort_id") UUID cohortId,
        @JsonProperty("status") String status,
        @JsonProperty("generated_at") Instant generatedAt,
        @JsonProperty("posts") Long posts,
        @JsonProperty("questions_unanswered") Long questionsUnanswered,
        @JsonProperty("answers_validated_by_teacher") Long answersValidatedByTeacher,
        @JsonProperty("open_reports") Long openReports,
        @JsonProperty("active_participants_7d") Long activeParticipants7d,
        @JsonProperty("median_first_response_seconds") Double medianFirstResponseSeconds,
        @JsonProperty("questions_resolved_pct") Double questionsResolvedPct
) {
}
