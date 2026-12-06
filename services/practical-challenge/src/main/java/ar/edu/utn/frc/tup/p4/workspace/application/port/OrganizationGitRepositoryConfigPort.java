package ar.edu.utn.frc.tup.p4.workspace.application.port;

import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;

import java.util.UUID;

/**
 * Port that resolves the template Git configuration of one institutional
 * organization owned by Backoffice. It is the only supported source for the
 * organization where challenge templates are created and read; the flow must
 * resolve it from a persisted tenant before touching Git and must never fall
 * back to a per-cohort configuration, to properties or to another organization.
 * It never returns credentials: the configuration is provider, organization,
 * base URL and installation reference only.
 */
@SuppressWarnings("PMD.CommentSize")
public interface OrganizationGitRepositoryConfigPort {

    /**
     * Resolves the template Git configuration of the requested organization.
     * @param organizationId institutional organization of the persisted challenge,
     *        attempt or parent resource; never a free request value
     * @return the resolved configuration, never {@code null}
     * @throws ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryNotConfiguredException
     *         when the organization has no integration configured
     * @throws ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryInoperableException
     *         when the integration exists but is not operable
     * @throws ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryUnavailableException
     *         when the dependency is unreachable, times out, fails or answers
     *         a configuration of another organization
     */
    OrganizationGitRepositoryConfig resolve(UUID organizationId);
}
