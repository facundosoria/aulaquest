package ar.edu.utn.frc.tup.p4.administration.dtos.catalog;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Public capability view for a parameter declared by an owning service. */
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ParameterCapabilityDto {
    /** Stores or describes @JsonProperty("param_key"). */
    @JsonProperty("param_key")
    private String paramKey;
    /** Stores or describes name. */
    private String name;
    /** Stores or describes description. */
    private String description;
    /** Stores or describes @JsonProperty("parameter_type"). */
    @JsonProperty("parameter_type")
    private String parameterType;
    /** Ownership scope declared by the capability producer. */
    private String scope;
    /** Stores or describes @JsonProperty("value_type"). */
    @JsonProperty("value_type")
    private String valueType;
    /** Stores or describes @JsonProperty("default_value"). */
    @JsonProperty("default_value")
    private Object defaultValue;
    /** Stores or describes @JsonProperty("validation_rules"). */
    @JsonProperty("validation_rules")
    private Object validationRules;
    /** Stores or describes readiness. */
    private String readiness;
    /** Stores or describes status. */
    private String status;
    /** Stores or describes drift. */
    private boolean drift;
}
