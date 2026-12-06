package ar.edu.utn.frc.tup.p4.dtos.llm;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * RFC 7807 problem detail returned by LLM service
 * (contract {@code b8-candidate-1} §8).
 *
 * @param code contract error code string
 * @param retryable whether the error is retryable
 * @param requestId correlation request ID
 * @param detail human readable error detail
 * @param title error title
 * @param status HTTP status code
 * @param type problem type URI
 * @param instance problem instance URI
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LlmProblemDetailDto(
        @JsonProperty("code") String code,
        @JsonProperty("retryable") Boolean retryable,
        @JsonProperty("request_id") @JsonAlias("requestId") String requestId,
        @JsonProperty("detail") String detail,
        @JsonProperty("title") String title,
        @JsonProperty("status") Integer status,
        @JsonProperty("type") String type,
        @JsonProperty("instance") String instance
) {
}
