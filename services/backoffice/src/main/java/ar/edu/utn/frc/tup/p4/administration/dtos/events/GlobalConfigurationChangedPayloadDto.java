package ar.edu.utn.frc.tup.p4.administration.dtos.events;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;
import lombok.Getter;

/**
 * Payload of the event that announces the change of a global parameter.
 * It carries the fields of section 4.10 of contratos-kafka v8 (SkillHub) plus
 * value and version (issue #181) and parameter_type (S3-04), all added without
 * a new event_version: a consumer that ignores unknown fields keeps working.
 */
@Getter
@Builder
public final class GlobalConfigurationChangedPayloadDto {

    /**
     * Parameter identifier in the registry, e.g. "PAR-01". It is also the
     * Kafka partition key.
     */
    @JsonProperty("param_key")
    private final String paramKey;

    /**
     * Value after the change as JSON (number, text, array or object), the
     * same shape the GET of the parameter returns.
     */
    private final Object value;

    /**
     * Version of the parameter after the change. It only grows, so a consumer
     * drops an event whose version is not greater than the one it applied.
     */
    private final Integer version;

    /**
     * Classification of the parameter ("COURSE" or "SYSTEM"), added without a
     * new event_version (S3-04). The Courses service (T02) processes only
     * COURSE and ignores the rest. Null for a legacy parameter without type.
     */
    @JsonProperty("parameter_type")
    private final String parameterType;

    /**
     * Value before the change, as a string, or null when there was none
     * (first version).
     */
    @JsonProperty("old_value")
    private final String oldValue;

    /**
     * Value after the change, as a string. Consumers convert it to the type
     * they expect.
     */
    @JsonProperty("new_value")
    private final String newValue;

    /**
     * Identifier of the user who made the change.
     */
    @JsonProperty("changed_by")
    private final String changedBy;

    /**
     * Instant of the change, in ISO-8601 UTC.
     */
    @JsonProperty("changed_at")
    private final String changedAt;
}
