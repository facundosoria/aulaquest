package ar.edu.utn.frc.tup.p4.administration.dtos.events;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;
import lombok.Getter;

/**
 * Payload of the PARAMETER_DEFINITION_CREATED event (S3-04), published to
 * administration.events when an admin creates a dynamic parameter definition.
 * The contract is docs/sprint03/contrato-evento-parameter-definition-created.md.
 */
@Getter
@Builder
public final class ParameterDefinitionCreatedPayloadDto {

    /** Parameter key of the new definition; it is also the Kafka partition key. */
    @JsonProperty("param_key")
    private final String paramKey;

    /** Human-readable name of the parameter. */
    @JsonProperty("name")
    private final String name;

    /** Description of what the parameter governs. */
    @JsonProperty("description")
    private final String description;

    /** Owning microservice, e.g. "T10_ROADMAP". */
    @JsonProperty("owner_microservice")
    private final String ownerMicroservice;

    /** Classification of the parameter: "COURSE" or "SYSTEM". */
    @JsonProperty("parameter_type")
    private final String parameterType;

    /** Data type of the value, e.g. "INTEGER". */
    @JsonProperty("value_type")
    private final String valueType;

    /** Validation rules of the value as JSON, or null when there are none. */
    @JsonProperty("validation_rules")
    private final Object validationRules;

    /** Global default value as JSON, the same shape the GET returns. */
    @JsonProperty("default_value")
    private final Object defaultValue;

    /** Lifecycle status of the definition, "ACTIVE" on creation. */
    @JsonProperty("status")
    private final String status;

    /** Version of the parameter value; 1 on creation. */
    @JsonProperty("version")
    private final Integer version;

    /** Instant of the creation, in ISO-8601 UTC. */
    @JsonProperty("created_at")
    private final String createdAt;

    /** Identifier of the admin who created the definition. */
    @JsonProperty("created_by")
    private final String createdBy;
}
