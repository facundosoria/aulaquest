package ar.edu.utn.frc.tup.p4.composition.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One reason a composition document is not valid.
 * @param code stable machine code
 * @param componentId the component the reason is about, null for the document
 * @param message human-readable explanation
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CompositionDiagnostic(
        @JsonProperty("code") String code,
        @JsonProperty("component_id") String componentId,
        @JsonProperty("message") String message) {
}
