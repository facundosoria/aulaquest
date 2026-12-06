package ar.edu.utn.frc.tup.p4.community.integration.roadmap;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Opening window of a challenge in a course cohort, already resolved by tpi-roadmap.
 *
 * @param challengeId {@code challenge_id}
 * @param courseCohortId {@code course_cohort_id}
 * @param from {@code from}: first instant at which the challenge can be opened (inclusive)
 * @param until {@code until}: instant from which nobody in the cohort can open an attempt
 *     (exclusive), or {@code null} when the opening never closes for someone
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record ChallengeWindow(
        @JsonProperty("challenge_id") UUID challengeId,
        @JsonProperty("course_cohort_id") UUID courseCohortId,
        @JsonProperty("from") OffsetDateTime from,
        @JsonProperty("until") OffsetDateTime until) {
}
