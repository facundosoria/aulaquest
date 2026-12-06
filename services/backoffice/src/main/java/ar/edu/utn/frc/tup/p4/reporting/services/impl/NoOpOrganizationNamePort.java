package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.services.OrganizationNamePort;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Name resolver used while the T01 adapter is off
 * (reporting.access.t01-organization-name-enabled): it knows no name, so
 * the header of a report carries none and T01 is never called.
 */
@Component
@NoArgsConstructor
public class NoOpOrganizationNamePort implements OrganizationNamePort {

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<String> displayName(final UUID organizationId) {
        return Optional.empty();
    }
}
