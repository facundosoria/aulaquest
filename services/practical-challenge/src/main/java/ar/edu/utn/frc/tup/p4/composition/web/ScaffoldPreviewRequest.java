package ar.edu.utn.frc.tup.p4.composition.web;

import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSyncRequest.TemplateRefExpectation;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Asks for the files of a new component. Nothing is stored: the answer is a proposal the editor merges into its
 * draft and saves through the ordinary template save.
 * @param expectedRefs the refs the editor observed, with the zero sha for an absent branch, as the save requires
 * @param intent what to add
 * @param draft the current state of the editor, optional
 * @param includeExamples whether the pinned template should also copy the example files it stages under
 *        {@code examples/}; absent means no. Authoring only, so it never reaches the composition document
 * @param stackId optional web stack the professor picked for the new component; absent keeps the component on the
 *        mode of its capabilities, exactly as before the member existed
 */
@SuppressWarnings("PMD.CommentSize")
public record ScaffoldPreviewRequest(
        @JsonProperty("expected_refs") List<TemplateRefExpectation> expectedRefs,
        @JsonProperty("intent") Intent intent,
        @JsonProperty("draft") Draft draft,
        @JsonProperty("include_examples") Boolean includeExamples,
        @JsonProperty("stack_id") String stackId) {

    /** Absent means no, so a request written before the flag keeps asking for exactly what it asked before. */
    @SuppressWarnings("PMD.UnusedAssignment") // Compact record parameters initialize their implicit fields.
    public ScaffoldPreviewRequest {
        includeExamples = Boolean.TRUE.equals(includeExamples);
    }

    /**
     * Creates a request that asks for no examples and picks no stack.
     * @param expected the refs the editor observed
     * @param adding what to add
     * @param editorDraft the current state of the editor
     */
    public ScaffoldPreviewRequest(List<TemplateRefExpectation> expected, Intent adding, Draft editorDraft) {
        this(expected, adding, editorDraft, false, null);
    }

    /**
     * Creates a request that picks no stack.
     * @param expected the refs the editor observed
     * @param adding what to add
     * @param editorDraft the current state of the editor
     * @param examples whether the examples the template stages are copied to the component
     */
    public ScaffoldPreviewRequest(List<TemplateRefExpectation> expected, Intent adding, Draft editorDraft,
            boolean examples) {
        this(expected, adding, editorDraft, examples, null);
    }

    /**
     * What to add.
     * @param technologyId catalog technology
     * @param function BACKEND or FRONTEND
     * @param name component id
     * @param rootPath directory of the component
     * @param displayName optional human-readable name the student sees; stripped, blank means absent, and it is
     *        validated like the one of the composition document
     */
    public record Intent(
            @JsonProperty("technology_id") String technologyId,
            @JsonProperty("function") String function,
            @JsonProperty("name") String name,
            @JsonProperty("root_path") String rootPath,
            @JsonProperty("display_name") String displayName) {

        /**
         * Creates an intent without a display name.
         * @param technology catalog technology
         * @param executionFunction BACKEND or FRONTEND
         * @param componentId component id
         * @param componentRoot directory of the component
         */
        public Intent(String technology, String executionFunction, String componentId, String componentRoot) {
            this(technology, executionFunction, componentId, componentRoot, null);
        }
    }

    /**
     * The editor state that is not in Git yet.
     * @param compositionJson the composition text of the draft, null to use the saved one
     * @param evaluationJson the private evaluation text of the draft, null to use the saved one; the added component
     *        gets its entry in it
     * @param paths every path of the draft, null to use the saved ones; used to refuse overwrites and to know which
     *        files a move of the root project carries
     * @param files optional content of draft files, preferred over the saved revision for the files a move of the
     *        root project carries; a file with no content here falls back to the saved one
     */
    public record Draft(
            @JsonProperty("composition_json") String compositionJson,
            @JsonProperty("evaluation_json") String evaluationJson,
            @JsonProperty("paths") List<String> paths,
            @JsonProperty("files") List<DraftFile> files) {

        /**
         * Creates a draft that sends no file contents.
         * @param composition the composition text of the draft
         * @param evaluation the private evaluation text of the draft
         * @param draftPaths every path of the draft
         */
        public Draft(String composition, String evaluation, List<String> draftPaths) {
            this(composition, evaluation, draftPaths, null);
        }
    }

    /**
     * The content of a draft file.
     * @param path repository relative path
     * @param content text content
     */
    public record DraftFile(
            @JsonProperty("path") String path,
            @JsonProperty("content") String content) {
    }
}
