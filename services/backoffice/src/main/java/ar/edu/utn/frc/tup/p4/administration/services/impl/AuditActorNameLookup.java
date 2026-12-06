package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.services.ExportNameResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reuses the reporting directory adapter, which delegates to
 * UserDirectoryNameLookup.
 * Its existing feature flag, tenant token and usersBatchSize apply without a
 * new client.
 */
@Component
@RequiredArgsConstructor
public class AuditActorNameLookup {

    /** Existing public port of the batched users directory lookup. */
    private final ExportNameResolver nameResolver;

    /**
     * Resolves distinct nonblank actors through the existing directory adapter.
     * @param actorIds actors in the filtered audit, possibly repeated
     * @param organizationId requested organization, asserted by the directory
     * token
     * @return known names by actor id; unavailable and disabled lookup return
     * no names
     */
    public Map<String, String> namesOf(Collection<String> actorIds, UUID organizationId) {
        List<String> ids = actorIds.stream().filter(StringUtils::hasText).distinct().toList();
        return ids.isEmpty() ? Map.of() : nameResolver.studentNames(ids, organizationId);
    }
}
