package ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Authorization URL of a new installation flow. The plain state only exists here.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StartInstallationResponseDto {

    /** URL the administrator must open to install the GitHub App. */
    @JsonProperty("authorization_url")
    private String authorizationUrl;

    /** Instant the flow expires. */
    @JsonProperty("expires_at")
    private Instant expiresAt;
}
