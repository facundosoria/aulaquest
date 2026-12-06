package ar.edu.utn.frc.tup.p4.vpcr.dtos.review;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Readiness of the VPCR content version for a challenge, without exposing the
 * full authoring aggregate. Content readiness is distinct from challenge
 * publication in the Engine lifecycle.
 * @param contentReady whether a READY content version exists
 * @param versionNumber the READY version number, null when content is not ready
 */
public record ReviewContentStatusResponse(
        @JsonProperty("content_ready") boolean contentReady,
        @JsonProperty("version_number") Integer versionNumber) {
}
