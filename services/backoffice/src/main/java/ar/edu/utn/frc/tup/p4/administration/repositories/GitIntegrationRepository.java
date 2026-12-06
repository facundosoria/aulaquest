package ar.edu.utn.frc.tup.p4.administration.repositories;

import ar.edu.utn.frc.tup.p4.administration.entities.GitIntegration;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/**
 * Persistence of the Git integrations.
 */
public interface GitIntegrationRepository extends JpaRepository<GitIntegration, UUID> {

    /**
     * Finds the integration of an organization.
     * @param organizationId organization to look up
     * @return the integration, if that organization ever configured it
     */
    Optional<GitIntegration> findByOrganizationId(UUID organizationId);

    /**
     * Finds which organization already owns a GitHub installation.
     * @param installationId GitHub installation to look up
     * @return the integration that has already claimed the installation
     */
    Optional<GitIntegration> findByInstallationId(long installationId);
}
