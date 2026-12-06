package ar.edu.utn.frc.tup.p4.shared.integration.practical.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.Map;

/** Structured problem returned by Tema 05 when an attempt opening is rejected.
 * @param type stable problem type URI
 * @param title human-readable summary
 * @param status HTTP status declared by Tema 05
 * @param error legacy short error label
 * @param message legacy explanation
 * @param detail safe explanation
 * @param instance request that failed in Tema 05
 * @param code stable machine-readable code
 * @param params variable data of the code
 * @param errors field errors, empty when the cause is not a validation
 * @param timestamp UTC instant of the failure
 * @param retryAfterSeconds optional upstream retry hint
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record PracticalProblemResponse(
        @JsonProperty("type")
        String type,

        @JsonProperty("title")
        String title,

        @JsonProperty("status")
        Integer status,

        @JsonProperty("error")
        String error,

        @JsonProperty("message")
        String message,

        @JsonProperty("detail")
        String detail,

        @JsonProperty("instance")
        String instance,

        @JsonProperty("code")
        String code,

        @JsonProperty("params")
        Map<String, Object> params,

        @JsonProperty("errors")
        List<Object> errors,

        @JsonProperty("timestamp")
        String timestamp,

        @JsonProperty("retry_after_seconds")
        Long retryAfterSeconds) {
}
