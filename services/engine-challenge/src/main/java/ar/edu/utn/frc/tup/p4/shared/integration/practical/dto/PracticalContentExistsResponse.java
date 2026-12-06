package ar.edu.utn.frc.tup.p4.shared.integration.practical.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Tema 05 content confirmation for a practical challenge.
 *
 * @param challengeId challenge whose content was checked
 * @param contentExists whether Tema 05 has persisted content
 * @param gradingPlanActive whether the challenge owns an active grading plan,
 *        or null when Tema 05 does not say (a release that predates the field)
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PracticalContentExistsResponse(
        @JsonProperty("challenge_id")
        UUID challengeId,

        @JsonProperty("content_exists")
        boolean contentExists,

        @JsonProperty("grading_plan_active")
        Boolean gradingPlanActive) {
}
