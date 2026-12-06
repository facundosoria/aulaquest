package ar.edu.utn.frc.tup.p4.sql.application;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.inline.domain.ScoringMode;
import ar.edu.utn.frc.tup.p4.sql.domain.*;
import ar.edu.utn.frc.tup.p4.sql.engine.*;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlRunResponse;
import java.util.List;

/** Test-only golden engine for academic-flow regression. This is not isolated-execution evidence. */
public final class LocalSqlExecutionFixture implements SqlExecutionPort {
    private final H2SqlEngine engine;
    private final SqlProperties properties;

    public LocalSqlExecutionFixture(H2SqlEngine legacy, SqlProperties settings) {
        engine = legacy;
        properties = settings;
    }

    @Override
    public List<String> certify(SqlAnswerKey key) {
        return new LegacySqlKeyReadiness(engine, properties).problems(new AnswerKey(ChallengeType.SQL_QUERY,
                ScoringMode.ALL_OR_NOTHING, null, List.of(), List.of(), key));
    }

    @Override
    public List<SqlTableView> tables(String version, SqlAnswerKey key) {
        return new LegacySqlVisibleTables(new SqlCatalogReader(engine, properties)).of(java.util.UUID.fromString(version), key);
    }

    @Override
    public SqlRunResponse preview(String context, SqlAnswerKey key, String script) {
        SqlScript schema = SqlPolicy.checkSetup(key.schema(), SqlLimits.setup());
        String seed = key.visibleDataset().seed();
        List<SqlScript> setup = seed == null || seed.isBlank() ? List.of(schema)
                : List.of(schema, SqlPolicy.checkSetup(seed, SqlLimits.setup()));
        SqlRunResult result = engine.run(new SqlRunRequest(setup,
                SqlPolicy.checkStudent(script, key.kind(), SqlLimits.student()),
                key.kind().needsVerifyQuery() ? SqlPolicy.checkVerifyQuery(key.verifyQuery(), SqlLimits.student()) : null,
                properties.maxRunRows()));
        return result.isSuccess()
                ? new SqlRunResponse(SqlRunResponse.OK, result.table().columns(), result.table().rows(),
                        result.table().rows().size(), result.table().truncated(), result.durationMs(), null)
                : new SqlRunResponse(SqlRunResponse.ERROR, null, null, null, null, result.durationMs(),
                        SqlRunResponse.RunError.of(result.failure().kind().name(), result.failure().message(), result.failure().error()));
    }

    @Override
    public List<SqlGrader.Item> grade(String context, SqlAnswerKey key, String script) {
        return new LegacySqlGrader(engine, properties).grade(key, script).stream()
                .map(item -> new SqlGrader.Item(item.datasetId(), item.correct(), item.feedback())).toList();
    }

    @Override
    public void cancelVisible(String context) {
        throw new UnsupportedOperationException("the synchronous golden fixture has no remote operations");
    }
}
