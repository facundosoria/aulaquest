package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest.Draft;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSyncRequest.TemplateRefExpectation;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Asks for a composition manifest proposed from the projects the repository holds.
 * @param expectedRefs the refs the editor observed, the same shape the template save takes
 * @param draft the editor state; absent values fall back to the canonical template
 * @param choices what the professor decided about the projects that need a decision
 */
@SuppressWarnings("PMD.CommentSize")
public record DetectedCompositionRequest(
        @JsonProperty("expected_refs") List<TemplateRefExpectation> expectedRefs,
        @JsonProperty("draft") Draft draft,
        @JsonProperty("choices") List<Choice> choices) {

    /**
     * A decision about the project in one folder.
     * @param root the folder of the project, {@code .} for the root of the repository
     * @param function the logical function, {@code BACKEND} or {@code FRONTEND}
     * @param mode how it runs; absent means the default of the function
     */
    public record Choice(
            @JsonProperty("root") String root,
            @JsonProperty("function") String function,
            @JsonProperty("mode") String mode) {
    }
}
