package ar.edu.utn.frc.tup.p4.workspace.web.dto;

/**
 * A file the editor can see, projected to the editor root. It never carries
 * the repository url or the repository id.
 *
 * @param path the editor relative path of the file
 * @param content the textual content of the file
 */
public record WorkspaceFileResponse(String path, String content) {
}
