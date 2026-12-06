package ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Tema 04's content confirmation for a challenge.
 *
 * @param challengeId challenge whose content was checked
 * @param contentExists whether Tema 04 has persisted content
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TheoreticalContentExistsResponse(
        @JsonProperty("challenge_id")
        UUID challengeId,

        @JsonProperty("content_exists")
        boolean contentExists) {
}
