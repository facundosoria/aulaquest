package ar.edu.utn.frc.tup.p4.workspace.application.port;

/**
 * Base template resolved for a repository generation.
 *
 * @param repositoryUrl the repository url of the base template
 * @param commitSha the pinned commit sha of the template, may be null
 */
public record ResolvedBaseTemplate(String repositoryUrl, String commitSha) {
}
