package ar.edu.utn.frc.tup.p4.community.cohorts.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Provisioned cohort community as returned by {@code GET /cohorts/{cohortId}}.
 *
 * @param id community row identifier
 * @param cohortId {@code course_cohort_id} of tpi-course
 * @param courseBaseId base course the cohort belongs to
 * @param name community display name
 * @param status {@code ACTIVE} or {@code READ_ONLY}
 * @param createdAt creation timestamp
 * @param archivedAt archiving timestamp, {@code null} while the community is active
 * @param cohortColor {@code #RRGGBB} color the teacher chose for the cohort in tpi-course, for the
 *                    accent of the cards; {@code null} when there is none or tpi-course does not answer
 */
@SuppressWarnings("PMD.CommentSize")
public record CohortCommunityResponse(
        @JsonProperty("id") UUID id,
        @JsonProperty("cohort_id") UUID cohortId,
        @JsonProperty("course_base_id") UUID courseBaseId,
        @JsonProperty("name") String name,
        @JsonProperty("status") String status,
        @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("archived_at") Instant archivedAt,
        @JsonProperty("cohort_color") String cohortColor
) {
}
