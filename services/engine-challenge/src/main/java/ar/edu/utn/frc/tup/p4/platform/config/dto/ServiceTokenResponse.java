package ar.edu.utn.frc.tup.p4.platform.config.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Access token returned by the Users token endpoint.
 * @param accessToken bearer token
 * @param expiresIn advertised lifetime in seconds
 */
public record ServiceTokenResponse(
        @JsonProperty("access_token")
        String accessToken,
        @JsonProperty("expires_in")
        Long expiresIn) {
}
