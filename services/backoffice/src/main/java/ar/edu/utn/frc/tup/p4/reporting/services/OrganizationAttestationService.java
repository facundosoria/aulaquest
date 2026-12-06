package ar.edu.utn.frc.tup.p4.reporting.services;

/**
 * Registers the organization the Gateway attested for an authenticated
 * person. The Gateway only lets a person through when Users holds the
 * organization as active, so Reporting may accept its events even before
 * Users publishes a lifecycle event for it.
 */
public interface OrganizationAttestationService {

    /**
     * Registers the organization as active when it is still unknown.
     * Anything but a person with a valid UUID is ignored, and no failure
     * reaches the caller.
     *
     * @param principalType raw {@code X-Principal-Type} header, may be null
     * @param organizationHeader raw {@code X-Organization-Id}, may be null
     */
    void attest(String principalType, String organizationHeader);
}
