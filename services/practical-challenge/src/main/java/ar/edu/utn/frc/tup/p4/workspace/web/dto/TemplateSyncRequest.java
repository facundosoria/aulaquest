package ar.edu.utn.frc.tup.p4.workspace.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Body of a template commit: the files the editor is sending, the paths it
 * wants removed and the refs it observed when it loaded them. The expected refs
 * are mandatory: a save never overwrites a branch the editor did not read.
 *
 * @param files the files to commit, at least one
 * @param deletedPaths the repository relative paths to remove, may be null
 * @param expectedRefs the refs the editor observed; every touched ref must be present
 * @param operationId optional idempotency key of the save
 * @param commitMessage the professor's message for the content commits, required
 */
@SuppressWarnings("PMD.CommentSize")
public record TemplateSyncRequest(
        @NotEmpty(message = "The files are required") @Valid
        @JsonProperty("files") List<WorkspaceFilePayload> files,
        @JsonProperty("deleted_paths") List<String> deletedPaths,
        @NotNull(message = "The expected refs are required")
        @JsonProperty("expected_refs") List<@Valid TemplateRefExpectation> expectedRefs,
        @Size(max = TemplateSyncRequest.OPERATION_ID_LENGTH) @JsonProperty("operation_id") String operationId,
        @NotBlank(message = "The commit message is required")
        @JsonProperty("commit_message") String commitMessage) {

    /** Maximum save identifier width in storage. */
    private static final int OPERATION_ID_LENGTH = 100;

    /**
     * One ref the editor observed, with the commit it loaded. A null sha means
     * the branch did not exist when the editor loaded the template.
     *
     * @param ref full ref name, such as {@code refs/heads/main}
     * @param sha observed commit, or null when the branch was absent
     */
    public record TemplateRefExpectation(
            @NotBlank(message = "The ref name is required")
            @JsonProperty("ref") String ref,
            @JsonProperty("sha") String sha) {
    }
}
