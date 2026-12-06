package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.workspace.domain.CommitSummary;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.WorkspaceVersionResponse;

import java.util.List;

/**
 * Translates the commit summaries of the attempt branch into the version
 * response, so the controller never exposes the repository reference.
 */
final class WorkspaceVersionMapper {

    private WorkspaceVersionMapper() {
    }

    /**
     * Converts the commit summaries into the version history response, which
     * never exposes the file content, the repository url or the repository id.
     * @param commits the commit summaries, newest first
     * @return the version responses, newest first
     */
    static List<WorkspaceVersionResponse> toResponse(List<CommitSummary> commits) {
        return commits.stream()
                .map(commit -> new WorkspaceVersionResponse(
                        commit.sha(), commit.message(), commit.authorName(), commit.committedAt()))
                .toList();
    }
}
