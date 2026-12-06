package ar.edu.utn.frc.tup.p4.administration.dtos.llm.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Evaluator model as llm-service (T07) answers under the admin endpoints
 * ({@code DeploymentResponse}), kept apart from the frozen facade DTO
 * ({@link LlmModelDto}) so a change in the T07 wire never leaks to the ADMIN
 * screen. Unknown fields are ignored: T07 may add more.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class T07EvaluatorModelDto {

    /** Deployment id, the path variable of the T07 admin endpoints. */
    private UUID id;

    /** Provider credential the model was deployed with. */
    @JsonProperty("credential_id")
    private UUID credentialId;

    /** Provider key, e.g. "openai". */
    @JsonProperty("provider_key")
    private String providerKey;

    /** Display name of the provider credential. */
    @JsonProperty("credential_name")
    private String credentialName;

    /** Provider model id, e.g. "gpt-4o-mini". */
    @JsonProperty("model_id")
    private String modelId;

    /** Evaluator state: CANDIDATE, ACTIVE or DISABLED. */
    private String state;

    /** Registration instant. */
    @JsonProperty("created_at")
    private Instant createdAt;

    /** Candidate slot, 1 to 3. */
    @JsonProperty("candidate_slot")
    private Integer candidateSlot;

    /** When the model last answered the admin chat; T07 activates only then. */
    @JsonProperty("chat_verified_at")
    private Instant chatVerifiedAt;

    /** Certified capabilities of the deployment. */
    private Map<String, String> capabilities;
}
