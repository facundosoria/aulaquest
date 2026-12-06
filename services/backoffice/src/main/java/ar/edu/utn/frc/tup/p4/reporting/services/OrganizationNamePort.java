package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.organization.OrganizationReportProfile;
import java.util.Optional;
import java.util.UUID;

/**
 * Port to the name of an organization, which users-service (T01) owns. The
 * reports show it in their header; without it they simply carry no name.
 */
public interface OrganizationNamePort {

    /**
     * Looks up the name an organization shows to its users. It never fails:
     * when the service is off or does not answer, the name is just unknown.
     *
     * @param organizationId organization identifier
     * @return the display name, or the name when there is none; else empty
     */
    Optional<String> displayName(UUID organizationId);

    /**
     * Resolves organization metadata (display name, slug, status) for report headers.
     *
     * @param organizationId organization identifier
     * @return profile when resolvable, otherwise empty
     */
    default Optional<OrganizationReportProfile> findProfile(final UUID organizationId) {
        return displayName(organizationId).map(OrganizationReportProfile::ofName);
    }

    /**
     * Resolves a normalized PNG data URL for the organization logo.
     *
     * @param organizationId organization identifier
     * @return {@code data:image/png;base64,...} URI, or empty if absent
     */
    default Optional<String> logoDataUrl(final UUID organizationId) {
        return Optional.empty();
    }
}
