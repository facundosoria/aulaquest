package ar.edu.utn.frc.tup.p4.dtos.events;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Builder;

import java.util.Map;

/**
 * One entry of the {@code PARAMETER_CATALOG_DECLARED} snapshot: a parameter
 * Mercado reads, or has committed to read, so a Backoffice ADMIN can create
 * it (tpi-market#273, section 3).
 *
 * <p>{@code description} and {@code validation_rules} are optional and left
 * out of the JSON when they are {@code null}. The keys inside
 * {@code validation_rules} are written in snake_case by hand
 * ({@code min}, {@code max}, {@code min_length}...).</p>
 *
 * @param paramKey stable key with the {@code t09.} prefix, up to 50 characters
 * @param name readable name in Spanish, up to 100 characters
 * @param description what it controls, in Spanish, up to 500 characters
 * @param parameterType {@code COURSE} or {@code SYSTEM}
 * @param valueType {@code INTEGER}, {@code DECIMAL}, {@code BOOLEAN},
 *     {@code STRING}, {@code OBJECT} or {@code ARRAY}
 * @param defaultValue factory value, the same one Mercado uses with no data
 * @param validationRules declarative rules Backoffice understands
 * @param readiness {@code READY} when Mercado reads the key today,
 *     {@code PLANNED} when it is committed but not read yet
 */
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"param_key", "name", "description", "parameter_type", "value_type", "default_value",
        "validation_rules", "readiness"})
public record DeclaredParameterDto(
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
        String readiness
) {
}
