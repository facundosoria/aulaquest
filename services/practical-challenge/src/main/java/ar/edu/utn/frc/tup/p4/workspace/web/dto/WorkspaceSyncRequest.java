package ar.edu.utn.frc.tup.p4.workspace.web.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/**
 * Body of a workspace save or a template commit: the files the editor is
 * sending. It never carries a repository reference.
 *
 * @param files the files to commit, at least one
 */
public record WorkspaceSyncRequest(
        @NotEmpty(message = "The files are required") @Valid List<WorkspaceFilePayload> files) {
}
