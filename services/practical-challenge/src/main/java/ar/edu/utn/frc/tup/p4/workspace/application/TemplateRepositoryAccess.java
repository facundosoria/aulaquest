package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;

/**
 * The Git provider and the configuration that read the template repositories of the challenges.
 *
 * @param provider the provider port
 * @param config the configuration without credentials
 */
@SuppressWarnings("PMD.CommentSize")
public record TemplateRepositoryAccess(GitProviderPort provider, GitCourseConfig config) {
}
