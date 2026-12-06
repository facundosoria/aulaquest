package ar.edu.utn.frc.tup.p4.events;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

/**
 * Payload emitted by Backoffice when a new parameter definition is created.
 *
 * @param paramKey stable parameter key identifier
 * @param name human readable parameter name
 * @param description detailed description of the parameter purpose
 * @param ownerMicroservice microservice that owns the parameter
 * @param parameterType parameter scope type (e.g. COURSE, SYSTEM)
 * @param valueType data type (e.g. INTEGER, STRING, etc.)
 * @param validationRules validation constraints rules
 * @param defaultValue default parameter value
 * @param status parameter status
 * @param version version number
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record ParameterDefinitionCreatedPayload(
        @JsonProperty("param_key") String paramKey,
        String name,
        String description,
        @JsonProperty("owner_microservice") String ownerMicroservice,
        @JsonProperty("parameter_type") String parameterType,
        @JsonProperty("value_type") String valueType,
        @JsonProperty("validation_rules") Map<String, Object> validationRules,
        @JsonProperty("default_value") Object defaultValue,
        String status,
        Integer version) {
}
