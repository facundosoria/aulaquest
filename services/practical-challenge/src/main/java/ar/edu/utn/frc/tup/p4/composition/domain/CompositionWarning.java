package ar.edu.utn.frc.tup.p4.composition.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * What the professor must know about a composition that can still be published.
 * @param code stable machine code
 * @param componentId the component the warning is about, null for the document
 * @param message human-readable explanation
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CompositionWarning(
        @JsonProperty("code") String code,
        @JsonProperty("component_id") String componentId,
        @JsonProperty("message") String message) {
}
