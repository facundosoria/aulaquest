package ar.edu.utn.frc.tup.p4.composition.web;

import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSyncRequest.TemplateRefExpectation;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * An editor draft of the two composition files and the refs the editor observed.
 * @param expectedRefs the refs the editor observed, as the template save expects them
 * @param compositionJson the public topology text as the editor holds it
 * @param evaluationJson the private evaluation text, null when the draft has none
 */
@SuppressWarnings("PMD.CommentSize")
public record CompositionDraftValidationRequest(
        @JsonProperty("expected_refs") List<TemplateRefExpectation> expectedRefs,
        @JsonProperty("composition_json") String compositionJson,
        @JsonProperty("evaluation_json") String evaluationJson) {
}
