package ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Window Roadmap resolves for a challenge in a course cohort (#269).
 * It already intersects the section and node dates with the Courses DATE
 * conditions of the unit, so the engine never combines those sources itself.
 *
 * @param challengeId challenge the window belongs to
 * @param courseCohortId course cohort used to resolve it
 * @param from inclusive opening instant, or null when open from the start
 * @param until exclusive closing instant, or null when it never closes
 */
@SuppressWarnings("PMD.CommentSize")
@JsonIgnoreProperties(ignoreUnknown = true)
public record RoadmapChallengeWindow(
        @JsonProperty("challenge_id")
        UUID challengeId,
        @JsonProperty("course_cohort_id")
        UUID courseCohortId,
        @JsonProperty("from")
        OffsetDateTime from,
        @JsonProperty("until")
        OffsetDateTime until) {
}
