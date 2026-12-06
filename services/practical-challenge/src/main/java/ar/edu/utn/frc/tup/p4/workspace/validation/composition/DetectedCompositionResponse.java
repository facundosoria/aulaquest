package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import ar.edu.utn.frc.tup.p4.composition.web.CompositionReadResponse.BaselineView;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse.DiagnosticView;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse.ProposedFile;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * The proposal of a composition manifest. It is never applied by the server: the professor reviews it and saves it
 * through the ordinary template save.
 * @param status {@code PROPOSED}, {@code NEEDS_CHOICES} or {@code REJECTED}
 * @param baseline the refs the proposal was computed against
 * @param proposedFiles the files to add to the draft; the manifest is the first one. Never the private evaluation
 * @param questions what the professor must decide before a proposal can be made
 * @param diagnostics what must be repaired when rejected
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
public record DetectedCompositionResponse(
        @JsonProperty("status") String status,
        @JsonProperty("baseline") BaselineView baseline,
        @JsonProperty("proposed_files") List<ProposedFile> proposedFiles,
        @JsonProperty("questions") List<RoleQuestion> questions,
        @JsonProperty("diagnostics") List<DiagnosticView> diagnostics) {

    /** A manifest was proposed. */
    public static final String PROPOSED = "PROPOSED";

    /** The professor must decide something first. */
    public static final String NEEDS_CHOICES = "NEEDS_CHOICES";

    /** No manifest can be proposed. */
    public static final String REJECTED = "REJECTED";

    /**
     * A decision the detection cannot take by itself.
     * @param root the folder of the project the question is about
     * @param kind what is asked: {@code FUNCTION}
     * @param question the fixed text of the question
     * @param options the answers that are valid
     * @param suggestedOption the answer the usual combination suggests, absent when none does
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record RoleQuestion(
            @JsonProperty("root") String root,
            @JsonProperty("kind") String kind,
            @JsonProperty("question") String question,
            @JsonProperty("options") List<String> options,
            @JsonProperty("suggested_option") String suggestedOption) {
    }
}
