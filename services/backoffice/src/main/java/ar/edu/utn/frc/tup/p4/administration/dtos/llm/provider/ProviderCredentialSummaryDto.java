package ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Summary of an LLM provider credential registered on the upstream service,
 * excluding any secret material. T07 answers
 * {@code CredentialSummaryResponse}: the id travels as {@code id}, the status
 * as {@code state} and the rest of its fields are ignored.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProviderCredentialSummaryDto {

    /**
     * Unique identifier of the credential.
     */
    @JsonProperty("credential_id")
    @JsonAlias({"credentialId", "id"})
    private UUID credentialId;

    /**
     * Provider key to which this credential belongs.
     */
    @JsonProperty("provider_key")
    @JsonAlias("providerKey")
    private String providerKey;

    /**
     * Human-readable label for this credential.
     */
    @JsonProperty("display_name")
    @JsonAlias("displayName")
    private String displayName;

    /**
     * Current status (e.g., ACTIVE, DISABLED).
     */
    @JsonAlias("state")
    private String status;

    /**
     * Timestamp when the credential was created.
     */
    @JsonProperty("created_at")
    @JsonAlias("createdAt")
    private Instant createdAt;
}
