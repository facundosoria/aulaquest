package ar.edu.utn.frc.tup.p4.administration.services;

import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.GitIntegrationResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.ResolvedGitIntegrationDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.StartInstallationResponseDto;

import java.util.UUID;

/**
 * Use cases of the organization Git integration used by Practicos to create
 * template repositories. No secret is stored or returned by any of them.
 */
public interface GitIntegrationService {

    /**
     * Starts an installation flow for one organization. The GitHub login comes
     * from the verified response; the tenant is the trusted Gateway organization.
     * @param organizationId organization that owns the flow
     * @param actorId administrator that starts the flow
     * @param returnPath validated relative frontend path, or null
     * @return the authorization URL and the instant the flow expires
     */
    StartInstallationResponseDto startInstallation(UUID organizationId, String actorId, String returnPath);

    /**
     * Completes the installation received from the GitHub callback. The state is
     * the only authorization: an unknown, expired or used state changes nothing.
     * @param installationId installation id sent by GitHub, as received
     * @param state plain state of the authorization URL
     */
    void completeInstallation(String installationId, String state);

    /**
     * Cancels an installation flow and invalidates its single-use state.
     * @param state plain state of the authorization URL
     */
    void cancelInstallation(String state);

    /**
     * Reads the administrative view of the organization integration.
     * @param organizationId organization to read
     * @return the current configuration
     */
    GitIntegrationResponseDto find(UUID organizationId);

    /**
     * Enables or disables the organization integration, once per organization and key.
     * @param organizationId organization to change
     * @param enabled new value of the switch
     * @param idempotencyKey key of the request
     * @param actorId administrator that makes the change
     * @return the resulting configuration
     */
    GitIntegrationResponseDto updateEnabled(UUID organizationId, boolean enabled, String idempotencyKey, String actorId);

    /**
     * Resolves the integration of one organization for Practicos.
     * @param organizationId organization to resolve
     * @return the technical view, only when the integration is active and enabled
     */
    ResolvedGitIntegrationDto resolve(UUID organizationId);
}
