package ar.edu.utn.frc.tup.p4.workspace.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Read-only snapshot of the base template of a challenge type: what
 * {@code template/files?ref=main} would return for a freshly generated repository.
 *
 * @param snapshotId the base template commit sha the files were read at
 * @param baseRepository the base template repository the files come from
 * @param treeSha the Git tree sha of the base commit root
 * @param files the template files, with the item shape of {@code template/files}
 */
@SuppressWarnings("PMD.CommentSize")
public record TemplateSnapshotResponse(
        @JsonProperty("snapshot_id") String snapshotId,
        @JsonProperty("base_repository") String baseRepository,
        @JsonProperty("tree_sha") String treeSha,
        @JsonProperty("files") List<WorkspaceFileResponse> files) {
}
