package ar.edu.utn.frc.tup.p4.workspace.domain;

/**
 * A single file that travels between the web editor and the Git provider.
 *
 * @param path the repository relative path of the file
 * @param content the textual content of the file
 */
public record WorkspaceFile(String path, String content) {
}
