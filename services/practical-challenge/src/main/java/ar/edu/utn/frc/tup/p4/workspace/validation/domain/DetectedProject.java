package ar.edu.utn.frc.tup.p4.workspace.validation.domain;

/**
 * A project the descriptors of the repository reveal. It is only informative: the composition of components decides
 * roles and configuration later, from this list.
 *
 * @param root the folder that holds the descriptor, empty for the repository root
 * @param kind the kind of project: {@code maven}, {@code dotnet}, {@code node}, {@code angular}, {@code typescript}
 *        or {@code sql}
 * @param descriptor the descriptor file that revealed it
 * @param branch the template branch the descriptor lives in
 */
@SuppressWarnings("PMD.CommentSize")
public record DetectedProject(String root, String kind, String descriptor, String branch) {
}
