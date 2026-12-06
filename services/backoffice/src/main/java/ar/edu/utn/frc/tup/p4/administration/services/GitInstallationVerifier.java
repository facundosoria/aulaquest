package ar.edu.utn.frc.tup.p4.administration.services;

import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.VerifiedGitInstallationDto;

/**
 * Verifies, through Practical Challenges, that a GitHub installation id belongs
 * to the configured App and to an organization. The browser supplied id is
 * never trusted on its own.
 */
public interface GitInstallationVerifier {

    /**
     * Verifies the installation id against Practical Challenges.
     *
     * @param installationId positive GitHub installation id
     * @return the canonical verified installation
     */
    VerifiedGitInstallationDto verify(long installationId);
}
