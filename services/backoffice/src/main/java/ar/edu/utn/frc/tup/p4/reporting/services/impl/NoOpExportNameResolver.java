package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Name resolver used while reporting.export.names-enabled is off; on,
 * {@link DirectoryExportNameResolver} takes its place (#254). It knows nobody,
 * so the exports fall back to anonymous labels.
 */
@Component
@NoArgsConstructor
public class NoOpExportNameResolver implements ExportNameResolver {

    /**
     * {@inheritDoc}
     */
    @Override
    public Map<String, String> studentNames(final Collection<String> studentIds, final UUID organizationId) {
        return Map.of();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<String> courseName(final String courseId) {
        return Optional.empty();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<String> courseName(final String courseId, final UUID organizationId) {
        return Optional.empty();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Map<String, String> courseNames(final Collection<String> courseIds) {
        return Map.of();
    }
}
