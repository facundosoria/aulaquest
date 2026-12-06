package ar.edu.utn.frc.tup.p4.composition.web;

import ar.edu.utn.frc.tup.p4.composition.web.CompositionReadResponse.BaselineView;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Verdict on an editor draft together with whether the editor is still on the current refs.
 * @param baseline the current refs, null when the challenge has no saved revision
 * @param baselineCurrent whether the refs the editor observed are still the current ones; a stale editor can
 *        still be judged, but saving would be refused
 * @param validation the stateless verdict, which never repeats file content
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings("PMD.CommentSize")
public record CompositionDraftValidationResponse(
        @JsonProperty("baseline") BaselineView baseline,
        @JsonProperty("baseline_current") boolean baselineCurrent,
        @JsonProperty("validation") CompositionValidationResponse validation) {
}
