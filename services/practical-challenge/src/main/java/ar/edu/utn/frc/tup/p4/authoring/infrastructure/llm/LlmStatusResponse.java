package ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Safe status of a durable LLM request. It never carries a prompt, a snapshot
 * or provider details.
 * @param id durable request UUID
 * @param status remote state
 * @param failureCode safe failure code, when the request failed
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LlmStatusResponse(
        @JsonProperty("id") String id,
        @JsonProperty("status") String status,
        @JsonProperty("failure_code") String failureCode) {
}
