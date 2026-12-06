package ar.edu.utn.frc.tup.p4.parameters;

import java.util.Optional;
import java.util.UUID;

/**
 * Reads the effective value of an organization-owned dynamic parameter.
 */
public interface OrganizationParameterReader {

    /**
     * Reads the value of a parameter owned by a persisted organization.
     * @param organizationId owning organization, never the platform default
     * @param key exact parameter key
     * @param min smallest accepted value
     * @param max largest accepted value
     * @return the effective value of the requested organization
     */
    int getOrganizationInteger(UUID organizationId, String key, int min, int max);

    /**
     * Reads an optional string parameter; empty when unavailable.
     * @param organizationId owning organization, or {@code null} for an orgless read
     * @param key exact parameter key
     * @return the raw string value when present and readable, otherwise empty
     */
    default Optional<String> getOptionalString(UUID organizationId, String key) {
        return Optional.empty();
    }
}
