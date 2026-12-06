package ar.edu.utn.frc.tup.p4.composition.web;

import ar.edu.utn.frc.tup.p4.composition.web.CompositionReadResponse.BaselineView;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Proposal for a new component. It is never applied by the server.
 * @param status {@code PROPOSED} or {@code REJECTED}
 * @param baseline the refs the proposal was computed against
 * @param templateSource the pinned template the files come from, absent when none is verified
 * @param proposedFiles files to add to the draft; the updated composition is the first one
 * @param proposedDeletedPaths paths to delete, always empty: a scaffold never removes anything
 * @param diagnostics what must be repaired when rejected
 * @param warnings what the professor must know about a proposal that does not block it, always present
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
public record ScaffoldPreviewResponse(
        @JsonProperty("status") String status,
        @JsonProperty("baseline") BaselineView baseline,
        @JsonProperty("template_source") TemplateSourceView templateSource,
        @JsonProperty("proposed_files") List<ProposedFile> proposedFiles,
        @JsonProperty("proposed_deleted_paths") List<String> proposedDeletedPaths,
        @JsonProperty("diagnostics") List<DiagnosticView> diagnostics,
        @JsonProperty("warnings") List<DiagnosticView> warnings) {

    /** Copies the warnings, an empty list when there are none. */
    @SuppressWarnings("PMD.UnusedAssignment") // Compact record parameters initialize their implicit fields.
    public ScaffoldPreviewResponse {
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }

    /**
     * Creates a response without warnings.
     * @param outcome {@code PROPOSED} or {@code REJECTED}
     * @param refs the refs the proposal was computed against
     * @param template the pinned template
     * @param files files to add to the draft
     * @param deletedPaths paths to delete, always empty
     * @param problems what must be repaired when rejected
     */
    public ScaffoldPreviewResponse(String outcome, BaselineView refs, TemplateSourceView template,
            List<ProposedFile> files, List<String> deletedPaths, List<DiagnosticView> problems) {
        this(outcome, refs, template, files, deletedPaths, problems, List.of());
    }

    /**
     * The immutable template.
     * @param repository the repository
     * @param commitSha the full pinned commit
     */
    public record TemplateSourceView(
            @JsonProperty("repository") String repository,
            @JsonProperty("commit_sha") String commitSha) {
    }

    /**
     * A file to add.
     * @param path repository relative path
     * @param content text content
     */
    public record ProposedFile(
            @JsonProperty("path") String path,
            @JsonProperty("content") String content) {
    }

    /**
     * A problem.
     * @param code stable code
     * @param field intent field it belongs to
     * @param componentId component it is about
     * @param message explanation, never file content
     * @param repairable whether the professor can fix it
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DiagnosticView(
            @JsonProperty("code") String code,
            @JsonProperty("field") String field,
            @JsonProperty("component_id") String componentId,
            @JsonProperty("message") String message,
            @JsonProperty("repairable") boolean repairable) {
    }
}
