package ar.edu.utn.frc.tup.p4.community.integration.challenges;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Resumen de un desafío de tpi-engine-challenge.
 *
 * @param id identificador único del desafío
 * @param status estado actual del desafío
 * @param currentVersion versión actual del desafío
 * @param type tipo o modalidad del desafío
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ChallengeSummary(
        @JsonProperty("id") UUID id,
        @JsonProperty("status") ChallengeStatus status,
        @JsonProperty("current_version") Integer currentVersion,
        @JsonProperty("type") String type
) {
}
