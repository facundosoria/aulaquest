package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.util.List;

/**
 * Tells where a challenge template keeps its statement. The authoring module
 * decides it from the files currently in the repository; this helper exposes
 * the same rule to the provisioning module, which can only read the files from
 * the template snapshot while the repository does not exist yet. Both answers
 * are computed from the same content, so they cannot disagree for the same
 * template.
 */
@SuppressWarnings("PMD.CommentSize")
public final class StatementLayout {

    private StatementLayout() {
    }

    /**
     * Tells whether a template keeps the statement as a file of the repository
     * (the legacy layout), which means editing the statement requires a commit.
     * A template that is not legacy keeps the statement only in the challenge
     * row, so an edit is a plain database write.
     * @param editorRoot the configured editor root of the module
     * @param files the files of the template, as read from the repository or from the snapshot
     * @return {@code true} when the statement file is part of the template
     */
    public static boolean livesInRepository(String editorRoot, List<WorkspaceFile> files) {
        String legacyRoot = ChallengeTemplateContent.legacyEditorRoot(editorRoot, files);
        String statementPath = ChallengeTemplateContent.path(legacyRoot, ChallengeTemplateContent.STATEMENT_FILE);
        return files.stream().anyMatch(file -> statementPath.equals(file.path()));
    }
}
