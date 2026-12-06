package ar.edu.utn.frc.tup.p4.events;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

/**
 * One parameter that Courses declares as supported in its platform catalog.
 * @param paramKey stable dynamic parameter key
 * @param name Spanish display name shown to an administrator
 * @param description optional Spanish explanation of the controlled behavior
 * @param parameterType COURSE or SYSTEM
 * @param valueType declared JSON value type
 * @param defaultValue factory value used by the service
 * @param validationRules declarative rules understood by Backoffice
 * @param readiness READY when read by the service, otherwise PLANNED
 */
@SuppressWarnings("PMD.CommentSize")
public record DeclaredParameter(
        @JsonProperty("param_key") String paramKey,
        String name,
        String description,
        @JsonProperty("parameter_type") String parameterType,
        @JsonProperty("value_type") String valueType,
        @JsonProperty("default_value") Object defaultValue,
        @JsonProperty("validation_rules") Map<String, Object> validationRules,
        String readiness) {
}
