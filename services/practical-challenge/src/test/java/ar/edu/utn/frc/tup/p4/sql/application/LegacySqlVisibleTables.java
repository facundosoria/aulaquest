package ar.edu.utn.frc.tup.p4.sql.application;

import ar.edu.utn.frc.tup.p4.sql.domain.SqlAnswerKey;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlLimits;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlPolicy;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlSchemaTypes;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlScript;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlTableView;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlCatalogReader;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlGuardException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The tables of an exercise as the student sees them: the schema and the <em>visible</em> dataset applied
 * to a fresh database and read back from its catalog. The hidden datasets never take part. A grading
 * version never changes, so what is read from it is kept and the database is built once per version.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.PreserveStackTrace"})
public class LegacySqlVisibleTables {

    /**
     * Logger.
     */
    private static final Logger LOG = LoggerFactory.getLogger(LegacySqlVisibleTables.class);

    /**
     * Most grading versions kept; the oldest read goes first.
     */
    private static final int MAX_CACHED = 256;

    /**
     * Reads the catalog.
     */
    private final SqlCatalogReader reader;

    /**
     * Tables by grading version.
     */
    private final Map<UUID, List<SqlTableView>> cache = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                private static final long serialVersionUID = 1L;

                @Override
                protected boolean removeEldestEntry(Map.Entry<UUID, List<SqlTableView>> eldest) {
                    return size() > MAX_CACHED;
                }
            });

    /**
     * Creates the service.
     * @param catalogReader the reader of the catalog of a fresh database
     */
    public LegacySqlVisibleTables(SqlCatalogReader catalogReader) {
        this.reader = catalogReader;
    }

    /**
     * The tables of an exercise with the rows of its visible dataset.
     * @param gradingVersionId the grading version the key belongs to, which never changes
     * @param key the SQL part of the answer key
     * @return the tables, in the order the professor declared them; empty when they can not be read
     * @throws SqlUnavailableException when the service has no capacity to build them now
     */
    public List<SqlTableView> of(UUID gradingVersionId, SqlAnswerKey key) {
        List<SqlTableView> known = cache.get(gradingVersionId);
        if (known != null) {
            return known;
        }
        try {
            List<SqlTableView> built = reader.read(setupOf(key), SqlSchemaTypes.of(key.schema()));
            cache.put(gradingVersionId, built);
            return built;
        } catch (SqlGuardException stopped) {
            if (stopped.reason() == SqlGuardException.Reason.BUSY) {
                throw new SqlUnavailableException(stopped.getMessage());
            }
            LOG.warn("The tables of grading version {} could not be read: {}", gradingVersionId,
                    stopped.getMessage());
        } catch (IllegalStateException failed) {
            LOG.warn("The tables of grading version {} could not be read: {}", gradingVersionId,
                    failed.getMessage());
        }
        return List.of();
    }

    // Only the schema and the visible dataset: the hidden ones are never built here.
    private static List<SqlScript> setupOf(SqlAnswerKey key) {
        SqlScript schema = SqlPolicy.checkSetup(key.schema(), SqlLimits.setup());
        String seed = key.visibleDataset().seed();
        return seed == null || seed.isBlank() ? List.of(schema)
                : List.of(schema, SqlPolicy.checkSetup(seed, SqlLimits.setup()));
    }
}
