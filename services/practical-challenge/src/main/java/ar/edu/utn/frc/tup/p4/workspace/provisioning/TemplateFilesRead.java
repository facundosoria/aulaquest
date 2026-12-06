package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.util.List;
import java.util.UUID;

/**
 * Template files together with where they were read from.
 *
 * @param files the files of the template
 * @param snapshotId the base commit of the snapshot the files were served from,
 *        or null when they were read from the challenge repository
 * @param refs the observed branch map when the files came from the repository, null for a snapshot
 * @param versionId the latest finalized template version, or null when none exists yet
 */
@SuppressWarnings("PMD.CommentSize")
public record TemplateFilesRead(List<WorkspaceFile> files, String snapshotId, TemplateRefMap refs,
        UUID versionId) {

    /**
     * Creates a snapshot read.
     * @param templateFiles the files of the snapshot
     * @param snapshotCommit the base commit of the snapshot
     */
    public TemplateFilesRead(List<WorkspaceFile> templateFiles, String snapshotCommit) {
        this(templateFiles, snapshotCommit, null, null);
    }

    /**
     * Tells whether the files come from the template snapshot.
     * @return {@code true} when a snapshot served them
     */
    public boolean fromSnapshot() {
        return snapshotId != null;
    }

    /**
     * Reads the commit of one observed branch.
     * @param refName full ref name
     * @return the commit, or null when the branch or the observation is absent
     */
    public String refSha(String refName) {
        return refs == null ? null : refs.sha(refName).orElse(null);
    }
}
