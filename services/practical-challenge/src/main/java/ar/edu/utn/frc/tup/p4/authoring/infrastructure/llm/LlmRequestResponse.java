package ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Answer of the LLM service to a durable request. The durable request UUID is
 * the only value used; it is persisted and must match the returned change set.
 * @param id durable request UUID
 * @param requestId durable request UUID, accepted as an alias
 * @param status remote state
 * @param createdAt creation instant
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LlmRequestResponse(
        @JsonProperty("id") String id,
        @JsonProperty("request_id") String requestId,
        @JsonProperty("status") String status,
        @JsonProperty("created_at") String createdAt) {

    /**
     * Returns the durable request UUID, whichever accepted key carries it.
     * @return the durable request UUID, or null when absent
     */
    public String durableRequestId() {
        return id == null || id.isBlank() ? requestId : id;
    }
}
