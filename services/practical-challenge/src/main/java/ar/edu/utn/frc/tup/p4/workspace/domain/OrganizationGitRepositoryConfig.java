package ar.edu.utn.frc.tup.p4.workspace.domain;

import java.net.URI;

/**
 * Template Git configuration of one institutional organization resolved from
 * Backoffice. It is a distinct responsibility from {@link GitCourseConfig}: it
 * never describes the cohort organization that owns an attempt repository, only
 * the institutional organization where challenge templates live. It carries no
 * credentials: the installation is referenced by id and the token is minted at
 * call time by the provider.
 *
 * @param provider the provider that hosts the institutional template repositories
 * @param organization the organization that owns the template repositories
 * @param apiBaseUrl the provider API base URL used for that organization
 * @param installationId the provider App installation bound to that organization
 */
@SuppressWarnings("PMD.CommentSize")
public record OrganizationGitRepositoryConfig(GitProviderType provider, String organization, URI apiBaseUrl,
        long installationId) {

    /**
     * Converts the institutional configuration into the generic Git
     * configuration the existing authoring and read methods consume, preserving
     * the pinned installation so a template read never falls back to
     * organization discovery.
     * @return the equivalent course configuration with an explicit installation
     */
    public GitCourseConfig asCourseConfig() {
        return new GitCourseConfig(provider, organization, apiBaseUrl.toString(), installationId);
    }
}
