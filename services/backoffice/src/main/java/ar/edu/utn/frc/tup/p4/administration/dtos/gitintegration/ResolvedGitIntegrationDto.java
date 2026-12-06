package ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Technical view for Practicos. It deliberately carries no internal status,
 * actor, switch or any secret.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ResolvedGitIntegrationDto {

    /** AulaQuest organization UUID that owns the integration. */
    @JsonProperty("organization_id")
    private UUID organizationId;

    /** Git provider, e.g. GITHUB. */
    @JsonProperty("provider")
    private String provider;

    /** Linked organization. */
    @JsonProperty("organization")
    private String organization;

    /** Base URL of the provider API. */
    @JsonProperty("api_base_url")
    private String apiBaseUrl;

    /** Installation id assigned by GitHub. */
    @JsonProperty("installation_id")
    private Long installationId;
}
