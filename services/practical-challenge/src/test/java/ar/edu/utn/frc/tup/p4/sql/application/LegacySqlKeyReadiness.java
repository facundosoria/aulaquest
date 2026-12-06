package ar.edu.utn.frc.tup.p4.sql.application;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.inline.application.InlineKeyReadiness;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlAnswerKey;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlDataset;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlLimits;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlPolicy;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlScript;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlEngine;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlFailure;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlProperties;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlRunRequest;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlRunResult;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Readiness of an SQL challenge: the reference solution runs on the real
 * engine over every dataset. A reference that fails on a dataset, or that
 * returns no rows on all of them, would grade every student wrong, so the
 * challenge is not complete until it is fixed. Results are remembered by key
 * because the completeness rule is asked many times for the same content.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.CognitiveComplexity", "PMD.AvoidInstantiatingObjectsInLoops"})
public class LegacySqlKeyReadiness implements InlineKeyReadiness {

    /**
     * Logger.
     */
    private static final Logger LOG = LoggerFactory.getLogger(LegacySqlKeyReadiness.class);

    /**
     * Most keys remembered.
     */
    private static final int MAX_REMEMBERED = 128;

    /**
     * Engine.
     */
    private final SqlEngine engine;

    /**
     * Settings.
     */
    private final SqlProperties properties;

    /**
     * Problems found for the keys already checked.
     */
    private final Map<SqlAnswerKey, List<String>> remembered = new ConcurrentHashMap<>();

    /**
     * Creates the check.
     * @param sqlEngine the engine that runs the reference
     * @param settings the limits
     */
    public LegacySqlKeyReadiness(SqlEngine sqlEngine, SqlProperties settings) {
        this.engine = sqlEngine;
        this.properties = settings;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean appliesTo(ChallengeType type) {
        return type == ChallengeType.SQL_QUERY;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<String> problems(AnswerKey key) {
        SqlAnswerKey sql = key.sql();
        List<String> cached = remembered.get(sql);
        if (cached != null) {
            return cached;
        }
        Optional<List<String>> checked = check(sql);
        if (checked.isEmpty()) {
            return List.of();
        }
        if (remembered.size() >= MAX_REMEMBERED) {
            remembered.clear();
        }
        remembered.put(sql, checked.get());
        return checked.get();
    }

    // Empty when the engine was too busy to check, so that nothing is remembered about the key.
    private Optional<List<String>> check(SqlAnswerKey key) {
        SqlScript schema = SqlPolicy.checkSetup(key.schema(), SqlLimits.setup());
        SqlScript reference = SqlPolicy.checkReference(key.reference(), key.kind(), SqlLimits.student());
        SqlScript verify = key.kind().needsVerifyQuery()
                ? SqlPolicy.checkVerifyQuery(key.verifyQuery(), SqlLimits.student()) : null;
        List<String> problems = new ArrayList<>();
        boolean anyRows = false;
        for (SqlDataset dataset : key.datasets()) {
            List<SqlScript> setup = dataset.seed() == null || dataset.seed().isBlank() ? List.of(schema)
                    : List.of(schema, SqlPolicy.checkSetup(dataset.seed(), SqlLimits.setup()));
            SqlRunResult result = engine.run(new SqlRunRequest(setup, reference, verify, properties.maxGradingRows()));
            if (!result.isSuccess()) {
                if (result.failure().kind() == SqlFailure.Kind.BUSY) {
                    LOG.warn("The reference of an SQL challenge could not be checked: the engine is busy");
                    return Optional.empty();
                }
                problems.add("dataset " + dataset.id() + ": the reference fails: " + result.failure().message());
            } else if (result.table().truncated()) {
                problems.add("dataset " + dataset.id() + ": the reference returns more than "
                        + properties.maxGradingRows() + " rows or " + properties.maxCells() + " cells");
            } else {
                anyRows = anyRows || !result.table().isEmpty();
            }
        }
        if (problems.isEmpty() && !anyRows) {
            problems.add("the reference returns no rows on any dataset, so it can not tell right from wrong");
        }
        return Optional.of(List.copyOf(problems));
    }
}
