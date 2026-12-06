package ar.edu.utn.frc.tup.p4.parameters;

import lombok.RequiredArgsConstructor;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Demo-only parameter reader: the internal demo has no external integration,
 * so it resolves the value the {@code DemoDataSeeder} published in memory. It is
 * absent outside {@code app.demo.enabled=true} and never a production fallback.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.demo", name = "enabled", havingValue = "true")
public class DemoOrganizationParameterReader implements OrganizationParameterReader {

    /** Seeded demo values, keyed by organization and parameter. */
    private final ParameterCache cache;

    /**
     * {@inheritDoc}
     */
    @Override
    public int getOrganizationInteger(UUID organizationId, String key, int min, int max) {
        return cache.getOrganizationInteger(organizationId, key, min, max);
    }
}
