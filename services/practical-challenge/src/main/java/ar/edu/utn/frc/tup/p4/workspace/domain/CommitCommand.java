package ar.edu.utn.frc.tup.p4.workspace.domain;

import java.util.List;

/**
 * Command that commits a set of editor files on a branch and removes the
 * paths the editor asked to delete. A deletion is a commit like any other, so
 * the removed content stays in the branch history.
 * @param branch the branch that receives the commit
 * @param message the commit message
 * @param authorName the display name of the commit author
 * @param authorEmail the email of the commit author
 * @param files the files to commit
 * @param deletedPaths the repository relative paths to remove
 */
@SuppressWarnings("PMD.CommentSize")
public record CommitCommand(String branch, String message, String authorName, String authorEmail,
        List<WorkspaceFile> files, List<String> deletedPaths) {
}
