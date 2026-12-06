package ar.edu.utn.frc.tup.p4.sql.application;

import ar.edu.utn.frc.tup.p4.sql.domain.SqlAnswerKey;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlTableView;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Cached visible catalog of an immutable version, built only in Sandbox. */
@Component
public class SqlVisibleTables {
    /** Maximum cached versions. */
    private static final int MAX_CACHED = 256;
    /** Remote-only execution port. */
    private final SqlExecutionPort executor;
    /** Successful version snapshots, in access order. */
    private final Map<CacheKey, List<SqlTableView>> cache = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                private static final long serialVersionUID = 1L;
                @Override
                protected boolean removeEldestEntry(Map.Entry<CacheKey, List<SqlTableView>> eldest) {
                    return size() > MAX_CACHED;
                }
            });

    /** @param remote remote-only SQL port */
    public SqlVisibleTables(SqlExecutionPort remote) {
        executor = remote;
    }

    /** Returns a catalog scoped to the owning organization.
     * @param version immutable version identity
     * @param key authoritative exercise
     * @param organizationId persisted owner of the exercise
     * @return cached or remotely built visible catalog
     */
    public List<SqlTableView> of(UUID version, SqlAnswerKey key, UUID organizationId) {
        CacheKey cacheKey = new CacheKey(version, organizationId);
        List<SqlTableView> cached = cache.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        List<SqlTableView> tables = List.copyOf(executor.tables(version.toString(), key, organizationId));
        cache.put(cacheKey, tables);
        return tables;
    }

    private record CacheKey(UUID version, UUID organizationId) {
    }
}
