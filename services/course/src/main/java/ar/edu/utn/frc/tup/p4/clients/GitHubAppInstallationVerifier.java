package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.dtos.VerifiedGitHubAppInstallationDto;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;

import java.util.UUID;

/**
 * Port that verifies, through Practical Challenges, that a GitHub installation
 * id belongs to the configured App and to an organization. This service never
 * holds the App private key and never trusts a browser supplied id.
 */
public interface GitHubAppInstallationVerifier {

    /**
     * Verifies the installation id against Practical Challenges.
     * @param installationId GitHub installation identifier
     * @param organizationId organization that owns the cohort flow
     * @return canonical verified installation
     */
    VerifiedGitHubAppInstallationDto verify(long installationId, UUID organizationId);

    /** Uses the active request organization when no cohort row is available.
     * @param installationId positive signed 64-bit GitHub installation id
     * @return canonical verified installation
     */
    default VerifiedGitHubAppInstallationDto verify(long installationId) {
        return verify(installationId, OrganizationScope.current());
    }
}
