package com.utn.tpi.roadmap.parameters;

import com.fasterxml.jackson.databind.JsonNode;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Atomically merges HTTP and Kafka revisions of owned keys, per organization.
 * The platform default and each organization override are separate entries:
 * an event for one organization never changes another one or the default,
 * and a platform event never touches an override.
 */
@Component
@RequiredArgsConstructor
public class DynamicParameterCache {

    /** Factory values and validation bounds. */
    private final ParameterCatalog catalog;
    /** Safe, localized diagnostics. */
    private final ParameterDiagnostics diagnostics;
    /** Latest revision per (organization or platform, key), even if invalid. */
    private final Map<Entry, Revision> values = new ConcurrentHashMap<>();

    /** Reads memory only: the bound organization's override, else the default.
     * @param key owned key
     * @param localValue value kept until a remote revision arrives
     * @return effective integer
     */
    public int integer(String key, int localValue) {
        Optional<UUID> organizationId = OrganizationContext.current();
        if (organizationId.isPresent()) {
            Revision override = values.get(new Entry(organizationId.get(), key));
            if (override != null && override.value() != null) {
                return override.value();
            }
        }
        Revision platform = values.get(new Entry(null, key));
        return platform == null ? localValue : platform.value();
    }

    /** Applies a platform default revision.
     * @param key owned key; unknown keys are ignored
     * @param value untrusted JSON integer
     * @param version positive remote revision
     * @param active whether the definition is active
     */
    public void apply(String key, JsonNode value, long version, boolean active) {
        apply(null, key, value, version, active);
    }

    /** Applies a revision; an invalid or inactive one still keeps its version.
     * @param organizationId organization of the revision; null for the default
     * @param key owned key; unknown keys are ignored
     * @param value untrusted JSON integer
     * @param version positive remote revision
     * @param active whether the definition is active
     */
    public void apply(UUID organizationId, String key, JsonNode value, long version, boolean active) {
        if (version <= 0) {
            return;
        }
        catalog.declaration(key).ifPresent(definition -> values.compute(new Entry(organizationId, key),
                (entry, previous) -> previous != null && version <= previous.version() ? previous
                        : revision(entry, definition, value, version, active)));
    }

    private Revision revision(Entry entry, ParameterCatalog.Declaration definition, JsonNode value,
                              long version, boolean active) {
        boolean valid = withinBounds(definition, value);
        if (active && !valid) {
            diagnostics.warn("invalid-value", entry.key(), version);
        }
        if (active && valid) {
            return new Revision(value.intValue(), version);
        }
        // The default falls back to its factory value; an override just stops applying.
        return new Revision(entry.organizationId() == null ? definition.defaultValue() : null, version);
    }

    private static boolean withinBounds(ParameterCatalog.Declaration definition, JsonNode value) {
        return value != null && value.isIntegralNumber() && value.canConvertToInt()
                && value.intValue() >= definition.validationRules().get("min")
                && value.intValue() <= definition.validationRules().get("max");
    }

    /** Cache entry: an organization override, or the platform default.
     * @param organizationId organization, or null for the platform default
     * @param key owned key
     */
    private record Entry(UUID organizationId, String key) {
    }

    /** Last revision and its safe effective value.
     * @param value validated integer; null when an override stopped applying
     * @param version last observed revision, not merely last valid revision
     */
    private record Revision(Integer value, long version) {
    }
}
