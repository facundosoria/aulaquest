package ar.edu.utn.frc.tup.p4.community.cohorts.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * Detailed admin representation of a cohort community with full metrics.
 *
 * @param id community identifier
 * @param cohortId course cohort identifier
 * @param organizationId owning organization identifier
 * @param courseBaseId parent course base identifier
 * @param name community name
 * @param status ACTIVE or READ_ONLY
 * @param createdAt instant the community was created
 * @param archivedAt instant when archived, null if active
 * @param cohortColor visual color of the cohort from courses, or null
 * @param postsCount total visible posts
 * @param questionsCount total questions
 * @param questionsUnansweredCount visible questions without visible answer
 * @param openReportsCount open reports waiting for resolution
 * @param activeParticipants7d distinct active participants in the last 7 days
 * @param medianFirstResponseSeconds median seconds to first response, or null
 * @param questionsResolvedPct percentage of resolved questions with accepted answer, or null
 * @param answersValidatedByTeacher count of answers validated by teacher
 */
@Schema(description = "Detalle administrativo completo de una comunidad de cohorte")
@SuppressWarnings("PMD.CommentSize")
public record AdminCommunityDetailResponse(
        @JsonProperty("id") UUID id,
        @JsonProperty("cohort_id") UUID cohortId,
        @JsonProperty("organization_id") UUID organizationId,
        @JsonProperty("course_base_id") UUID courseBaseId,
        @JsonProperty("name") String name,
        @JsonProperty("status") String status,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("archived_at") Instant archivedAt,
        @JsonProperty("cohort_color") String cohortColor,
        @JsonProperty("posts_count") long postsCount,
        @JsonProperty("questions_count") long questionsCount,
        @JsonProperty("questions_unanswered_count") long questionsUnansweredCount,
        @JsonProperty("open_reports_count") long openReportsCount,
        @JsonProperty("active_participants_7d") long activeParticipants7d,
        @JsonProperty("median_first_response_seconds") Double medianFirstResponseSeconds,
        @JsonProperty("questions_resolved_pct") Double questionsResolvedPct,
        @JsonProperty("answers_validated_by_teacher") long answersValidatedByTeacher
) {
}
