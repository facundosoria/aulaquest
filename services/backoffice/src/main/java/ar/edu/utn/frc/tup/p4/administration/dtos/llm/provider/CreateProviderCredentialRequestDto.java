package ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Request payload to create a new provider credential on the upstream LLM
 * service. Secrets are write-only and never exposed in logs or string
 * representations.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CreateProviderCredentialRequestDto {

    /**
     * Unique key identifying the provider (e.g. anthropic, openai).
     */
    @NotBlank(message = "provider_key is required")
    @JsonProperty("provider_key")
    @JsonAlias({"providerKey", "provider_key"})
    private String providerKey;

    /**
     * Human-readable label for this credential.
     */
    @NotBlank(message = "display_name is required")
    @JsonProperty("display_name")
    @JsonAlias({"displayName", "display_name"})
    private String displayName;

    /**
     * Non-secret configuration properties (e.g., baseUrl, organization).
     */
    private Map<String, String> configuration;

    /**
     * Secret credentials (e.g., apiKey, authToken). Write-only.
     */
    private Map<String, String> secrets;

    /**
     * Custom string representation to ensure secret values are never printed
     * in logs.
     *
     * @return sanitized string representation
     */
    @Override
    public String toString() {
        return "CreateProviderCredentialRequestDto(providerKey=" + providerKey
                + ", displayName=" + displayName
                + ", configuration=" + configuration
                + ", secrets=[PROTECTED])";
    }
}
