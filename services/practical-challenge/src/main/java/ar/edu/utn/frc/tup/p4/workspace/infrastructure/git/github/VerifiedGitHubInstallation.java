package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

/**
 * Installation verified with this service's own GitHub App credentials.
 * @param installationId verified installation identifier
 * @param organization canonical organization login
 * @param targetType verified target type, always {@code Organization}
 */
public record VerifiedGitHubInstallation(long installationId, String organization, String targetType) {
}
