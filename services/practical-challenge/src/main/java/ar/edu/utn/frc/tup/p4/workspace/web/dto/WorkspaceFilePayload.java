package ar.edu.utn.frc.tup.p4.workspace.web.dto;

import ar.edu.utn.frc.tup.p4.dtos.validation.SafeRelativePath;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * A single file sent by the editor in a save, a submission or a template
 * commit. It carries only the path and the content, never a repository
 * reference, so the client cannot choose where the code lands.
 *
 * @param path the repository relative path of the file
 * @param content the textual content of the file
 */
public record WorkspaceFilePayload(
        @NotBlank(message = "The file path is required") @SafeRelativePath String path,
        @NotNull(message = "The file content is required") String content) {
}
