package ar.edu.utn.frc.tup.p4.shared.events;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.util.Map;

/**
 * One dynamic parameter entry declared by {@code T03_CHALLENGES} in
 * {@link ChallengeEventTypes#PARAMETER_CATALOG_DECLARED}.
 *
 * @param paramKey stable parameter key prefixed with {@code t03.}
 * @param name human-readable Spanish label shown in Backoffice (up to 100 chars)
 * @param description optional Spanish description of what the parameter controls (up to 500 chars)
 * @param parameterType {@code COURSE} or {@code SYSTEM}
 * @param valueType {@code INTEGER}, {@code DECIMAL}, {@code BOOLEAN}, {@code STRING},
 *     {@code OBJECT}, or {@code ARRAY}
 * @param defaultValue factory default value applied when no override is cached
 * @param validationRules optional declarative validation bounds in snake_case
 * @param readiness {@code READY} when already read by the engine, or {@code PLANNED}
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({
    "param_key",
    "name",
    "description",
    "parameter_type",
    "value_type",
    "default_value",
    "validation_rules",
    "readiness"
})
@SuppressWarnings("PMD.CommentSize")
public record DeclaredParameter(
        @JsonProperty("param_key")
        String paramKey,
        @JsonProperty("name")
        String name,
        @JsonProperty("description")
        String description,
        @JsonProperty("parameter_type")
        String parameterType,
        @JsonProperty("value_type")
        String valueType,
        @JsonProperty("default_value")
        Object defaultValue,
        @JsonProperty("validation_rules")
        Map<String, Object> validationRules,
        @JsonProperty("readiness")
        String readiness) {
}
