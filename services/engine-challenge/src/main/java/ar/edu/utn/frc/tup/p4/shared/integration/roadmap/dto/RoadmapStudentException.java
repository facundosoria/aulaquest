package ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

/**
 * Per-student exception the Roadmap gate reports for one node (teacher reopening). Server-to-server
 * data: the student never sends it. Absent or null means the student has no exception.
 *
 * @param availableUntil instant the student may still open the challenge until, or null when the
 *     exception only grants retries
 * @param allowedRetries total retries granted to the student; it replaces the node value (it does
 *     not add to it), or null when the node value applies
 */
@SuppressWarnings("PMD.CommentSize")
@JsonIgnoreProperties(ignoreUnknown = true)
public record RoadmapStudentException(
        @JsonProperty("available_until")
        Instant availableUntil,

        @JsonProperty("allowed_retries")
        Integer allowedRetries) {
}
