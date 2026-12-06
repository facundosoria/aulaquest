package ar.edu.utn.frc.tup.p4.community.integration.challenges;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Response of {@code GET /api/engine-challenge/courses/{courseId}/attempts/open-count}.
 *
 * @param openCount {@code open_count}: attempts still open in the course cohort
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record OpenAttemptCount(@JsonProperty("open_count") Long openCount) {
}
