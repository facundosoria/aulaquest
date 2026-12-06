package ar.edu.utn.frc.tup.p4.composition.web;

import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest.Draft;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSyncRequest.TemplateRefExpectation;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Asks for the first composition of a draft.
 * @param expectedRefs the refs the editor observed, the same shape the template save takes
 * @param draft the editor state; absent values fall back to the canonical template
 * @param stackId optional web stack chosen in the creation screen; absent keeps the legacy console component
 * @param includeExamples whether the pinned stack template should also copy the example files it stages under
 *        {@code examples/}; absent means no. Authoring only, so it never reaches the composition document
 */
@SuppressWarnings("PMD.CommentSize")
public record InitialCompositionRequest(
        @JsonProperty("expected_refs") List<TemplateRefExpectation> expectedRefs,
        @JsonProperty("draft") Draft draft,
        @JsonProperty("stack_id") String stackId,
        @JsonProperty("include_examples") Boolean includeExamples) {

    /** Absent means no, so a request written before the flag keeps asking for exactly what it asked before. */
    @SuppressWarnings("PMD.UnusedAssignment") // Compact record parameters initialize their implicit fields.
    public InitialCompositionRequest {
        includeExamples = Boolean.TRUE.equals(includeExamples);
    }

    /**
     * Creates a request that chooses no stack and asks for no examples.
     * @param refs the refs the editor observed
     * @param editorDraft the editor state
     */
    public InitialCompositionRequest(List<TemplateRefExpectation> refs, Draft editorDraft) {
        this(refs, editorDraft, null, false);
    }

    /**
     * Creates a request that asks for no examples.
     * @param refs the refs the editor observed
     * @param editorDraft the editor state
     * @param stack the web stack chosen in the creation screen
     */
    public InitialCompositionRequest(List<TemplateRefExpectation> refs, Draft editorDraft, String stack) {
        this(refs, editorDraft, stack, false);
    }
}
