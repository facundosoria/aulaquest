package ar.edu.utn.frc.tup.p4.events.kafka;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

/**
 * One entry of the {@code parameters} list of the {@code PARAMETER_CATALOG_DECLARED} event: a constant this
 * service reads (or has committed to read) that an administrator could tune from the Backoffice. The wire is
 * {@code snake_case}, declared explicitly like the rest of the platform events.
 * @param paramKey stable key, starts with {@code t05.} ({@code param_key})
 * @param name readable name in Spanish, shown to the administrator, up to 100 characters
 * @param description what it controls, in Spanish, up to 500 characters
 * @param parameterType {@code COURSE} when a cohort may override it, {@code SYSTEM} otherwise
 *        ({@code parameter_type})
 * @param scope {@code PLATFORM} or {@code ORGANIZATION} ownership scope ({@code scope})
 * @param valueType {@code INTEGER}, {@code DECIMAL}, {@code BOOLEAN}, {@code STRING}, {@code OBJECT} or
 *        {@code ARRAY} ({@code value_type})
 * @param defaultValue declared capability value ({@code default_value}); it is not a runtime fallback
 * @param validationRules declarative rules the Backoffice understands, already in {@code snake_case}
 *        ({@code validation_rules}); omitted from the wire when empty
 * @param readiness {@code READY} when the service already reads the key, {@code PLANNED} when it is committed
 *        but not read yet
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings("PMD.CommentSize")
public record DeclaredParameter(
        @JsonProperty("param_key") String paramKey,
        @JsonProperty("name") String name,
        @JsonProperty("description") String description,
        @JsonProperty("parameter_type") String parameterType,
        @JsonProperty("scope") String scope,
        @JsonProperty("value_type") String valueType,
        @JsonProperty("default_value") Object defaultValue,
        @JsonProperty("validation_rules") Map<String, Object> validationRules,
        @JsonProperty("readiness") String readiness
) {
}
