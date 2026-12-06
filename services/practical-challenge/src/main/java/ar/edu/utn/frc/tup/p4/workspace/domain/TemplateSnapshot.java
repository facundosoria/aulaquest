package ar.edu.utn.frc.tup.p4.workspace.domain;

import java.util.List;

/**
 * Read-only copy of a base template: the files a freshly generated challenge
 * repository would serve from {@code template/files?ref=main}, public files of
 * {@code main} merged with the hidden files of the tests branch. It is
 * immutable and content-addressed by the base commit, so it never goes stale.
 * @param snapshotId the base template commit sha the files were read at
 * @param baseRepository the base template repository the files come from
 * @param treeSha the Git tree sha of the base commit root, as the provider reports it
 * @param files the template files, in the order the template read returns them
 */
@SuppressWarnings("PMD.CommentSize")
public record TemplateSnapshot(String snapshotId, String baseRepository, String treeSha,
        List<WorkspaceFile> files) {

    /**
     * Copies the file list so the snapshot cannot be mutated through it.
     */
    public TemplateSnapshot {
        files = List.copyOf(files);
    }
}
