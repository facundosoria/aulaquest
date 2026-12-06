package ar.edu.utn.frc.tup.p4.community.stats.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

/**
 * Global activity indicators of the community across an organization.
 * A value that cannot be computed is {@code null}, never zero; {@code status} says why.
 *
 * @param status OK or NO_DATA (the organization has no visible post)
 * @param generatedAt instant the figures were computed, UTC
 * @param posts visible posts across all cohorts of the organization
 * @param questions visible questions across all cohorts of the organization
 * @param questionsUnanswered visible questions without a visible answer
 * @param answers visible answers across all cohorts of the organization
 * @param answersValidatedByTeacher visible answers with the teacher seal
 * @param openReports reports waiting for a moderator in the organization
 * @param activeParticipants7d distinct people who posted, answered or commented in the last 7 days
 * @param cohortsWithActivity7d distinct cohorts with visible activity in the last 7 days
 */
@SuppressWarnings("PMD.CommentSize")
public record GlobalStatsResponse(
        @JsonProperty("status") String status,
        @JsonProperty("generated_at") Instant generatedAt,
        @JsonProperty("posts") Long posts,
        @JsonProperty("questions") Long questions,
        @JsonProperty("questions_unanswered") Long questionsUnanswered,
        @JsonProperty("answers") Long answers,
        @JsonProperty("answers_validated_by_teacher") Long answersValidatedByTeacher,
        @JsonProperty("open_reports") Long openReports,
        @JsonProperty("active_participants_7d") Long activeParticipants7d,
        @JsonProperty("cohorts_with_activity_7d") Long cohortsWithActivity7d
) {
}
