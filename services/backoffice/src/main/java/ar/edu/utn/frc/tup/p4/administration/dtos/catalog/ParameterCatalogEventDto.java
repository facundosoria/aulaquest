package ar.edu.utn.frc.tup.p4.administration.dtos.catalog;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Kafka envelope declaring an owner's parameter catalog.
 *
 * <p>The wire is snake_case only (contratos-kafka v11); unknown fields are
 * ignored.</p>
 */
@Getter
@Setter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ParameterCatalogEventDto {
    /** Unique id of the event, used for idempotency. */
    @JsonProperty("event_id")
    private String eventId;
    /** Event type, always PARAMETER_CATALOG_DECLARED here. */
    @JsonProperty("event_type")
    private String eventType;
    /** Version of the envelope contract; the platform only accepts 1. */
    @JsonProperty("event_version")
    private Integer eventVersion;
    /** Logical name of the producing service. */
    private String producer;
    /** Catalog metadata and parameter declarations. */
    private Payload payload;

    /** Catalog metadata and parameter declarations. */
    @Getter
    @Setter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Payload {
        /** Owning microservice, equal to the Kafka key. */
        @JsonProperty("owner_microservice")
        private String ownerMicroservice;
        /** Version of the declared list; only a greater one replaces the stored catalog. */
        @JsonProperty("catalog_version")
        private Long catalogVersion;
        /** The complete list of declared parameters. */
        private List<Entry> parameters;
    }

    /** One parameter entry included in a catalog declaration. */
    @Getter
    @Setter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Entry {
        /** Key of the parameter. */
        @JsonProperty("param_key")
        private String paramKey;
        /** Readable name, in Spanish. */
        private String name;
        /** What the parameter controls, in Spanish. */
        private String description;
        /** COURSE or SYSTEM. */
        @JsonProperty("parameter_type")
        private String parameterType;
        /** PLATFORM or ORGANIZATION; an absent value is treated as ORGANIZATION. */
        private String scope;
        /** INTEGER, DECIMAL, BOOLEAN, STRING, OBJECT or ARRAY. */
        @JsonProperty("value_type")
        private String valueType;
        /** Factory default value. */
        @JsonProperty("default_value")
        private Object defaultValue;
        /** Declarative validation rules, with snake_case keys. */
        @JsonProperty("validation_rules")
        private Object validationRules;
        /** READY when the service reads the key today, PLANNED when it is committed. */
        private String readiness;
    }
}
