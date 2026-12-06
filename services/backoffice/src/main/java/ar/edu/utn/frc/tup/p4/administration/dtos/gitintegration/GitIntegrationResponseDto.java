package ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * Administrative view of the organization Git integration.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GitIntegrationResponseDto {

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

    /** On/off switch. */
    @JsonProperty("enabled")
    private boolean enabled;

    /** Consolidated status. */
    @JsonProperty("status")
    private String status;

    /** Instant of the last change. */
    @JsonProperty("updated_at")
    private Instant updatedAt;
}
