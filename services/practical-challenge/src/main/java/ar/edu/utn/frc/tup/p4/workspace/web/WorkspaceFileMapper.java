package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.dtos.AttemptSubmissionFileChangeResponse;
import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionFileChange;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.WorkspaceFilePayload;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.WorkspaceFileResponse;

import java.util.List;

/**
 * Translates between the web file payloads and the workspace domain files, so
 * the mapping lives in one place and no controller repeats it.
 */
final class WorkspaceFileMapper {

    private WorkspaceFileMapper() {
    }

    /**
     * Converts the payloads sent by the editor into domain files.
     * @param payloads the payloads sent by the editor
     * @return the domain files
     */
    static List<WorkspaceFile> toDomain(List<WorkspaceFilePayload> payloads) {
        return payloads.stream().map(payload -> new WorkspaceFile(payload.path(), payload.content())).toList();
    }

    /**
     * Converts the domain files into the editor response, which never exposes
     * the repository url or the repository id.
     * @param files the domain files
     * @return the response files
     */
    static List<WorkspaceFileResponse> toResponse(List<WorkspaceFile> files) {
        return files.stream().map(file -> new WorkspaceFileResponse(file.path(), file.content())).toList();
    }

    /**
     * Converts the allowed submission diff files into the editor response.
     * @param changes the domain file changes, already filtered by the use case
     * @return the response file changes
     */
    static List<AttemptSubmissionFileChangeResponse> toChangeResponse(List<SubmissionFileChange> changes) {
        return changes.stream().map(change -> new AttemptSubmissionFileChangeResponse(change.path(),
                change.previousPath(), change.status(), change.additions(), change.deletions(), change.patch()))
                .toList();
    }
}
