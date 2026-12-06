package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.util.List;
import java.util.UUID;

/**
 * Port to the canonical template of a challenge: the files bound to the refs the professor's editor works on.
 * It is the only way the composition code reads Git, so every read is bound to immutable commits.
 */
@FunctionalInterface
@SuppressWarnings("PMD.CommentSize")
public interface CanonicalTemplateSource {

    /**
     * Reads the template of a challenge the professor owns.
     * @param challengeId the challenge id
     * @param professorId the id of the calling professor
     * @return the files and the baseline they were read at
     */
    CanonicalTemplate read(String challengeId, String professorId);

    /**
     * The revision the files were read at.
     * @param versionId the finalized ledger version, null when the ledger holds none
     * @param mainSha the observed commit of {@code main}, null when the branch is absent
     * @param testsSha the observed commit of {@code tests}, null when the branch is absent
     */
    record Baseline(UUID versionId, String mainSha, String testsSha) {
    }

    /**
     * Template files with the baseline they belong to.
     * @param baseline the revision, null when the files come from a snapshot that is not a saved revision
     * @param files the files, public and private, as the editor lists them
     */
    record CanonicalTemplate(Baseline baseline, List<WorkspaceFile> files) {

        /** Copies the file list. */
        @SuppressWarnings("PMD.UnusedAssignment") // Compact record parameters initialize their implicit fields.
        public CanonicalTemplate {
            files = files == null ? List.of() : List.copyOf(files);
        }
    }
}
