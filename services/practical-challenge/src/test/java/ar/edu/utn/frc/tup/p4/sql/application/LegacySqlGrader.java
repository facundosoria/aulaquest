package ar.edu.utn.frc.tup.p4.sql.application;

import ar.edu.utn.frc.tup.p4.sql.domain.SqlAnswerKey;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlDataset;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlDatasetFeedback;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlError;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlErrorCode;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlLimits;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlPolicy;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlPolicyViolationException;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlResultComparator;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlComparison;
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
import java.util.concurrent.TimeUnit;

/**
 * Grades the script of a student: for each dataset of the key it builds a
 * fresh database, runs the script of the student and the reference on equal
 * ones and compares what they leave. Hidden datasets only ever report that
 * the result matched, differed or failed.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops"})
public class LegacySqlGrader {

    /**
     * Logger. The script of the student is never logged, only its fingerprint.
     */
    private static final Logger LOG = LoggerFactory.getLogger(LegacySqlGrader.class);

    /**
     * Message for the datasets that were not reached before the time budget ran out.
     */
    private static final String OUT_OF_TIME = "The grading ran out of time before this dataset";

    /**
     * Message for an error on a hidden dataset, which must not reveal its data.
     */
    private static final String HIDDEN_ERROR = "The script failed on a hidden dataset";

    /**
     * Message when the reference of the exercise fails: it is not the fault of the student.
     */
    private static final String REFERENCE_FAILED =
            "The reference solution of the exercise failed on this dataset; tell your professor";

    /**
     * Engine.
     */
    private final SqlEngine engine;

    /**
     * Settings.
     */
    private final SqlProperties properties;

    /**
     * Creates the grader.
     * @param sqlEngine the engine that runs the scripts
     * @param settings the limits
     */
    public LegacySqlGrader(SqlEngine sqlEngine, SqlProperties settings) {
        this.engine = sqlEngine;
        this.properties = settings;
    }

    /**
     * Verdict of one dataset.
     * @param datasetId the id of the dataset
     * @param correct whether the result matched
     * @param feedback what the student is told
     */
    public record Item(String datasetId, boolean correct, SqlDatasetFeedback feedback) {
    }

    /**
     * Grades a script on every dataset of the key.
     * @param key the SQL part of the answer key
     * @param script the script of the student, may be null or blank
     * @return one verdict per dataset, in the order of the key
     * @throws SqlUnavailableException when the service had no capacity to run the scripts
     */
    public List<Item> grade(SqlAnswerKey key, String script) {
        SqlScript student;
        try {
            student = SqlPolicy.checkStudent(script, key.kind(), SqlLimits.student());
        } catch (SqlPolicyViolationException rejected) {
            return allFailed(key, rejected.getMessage(), rejected.error());
        }
        long budgetEnds = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(properties.gradingBudgetMs());
        SqlScript schema = SqlPolicy.checkSetup(key.schema(), SqlLimits.setup());
        SqlScript reference = SqlPolicy.checkReference(key.reference(), key.kind(), SqlLimits.student());
        SqlScript verify = key.kind().needsVerifyQuery()
                ? SqlPolicy.checkVerifyQuery(key.verifyQuery(), SqlLimits.student()) : null;
        List<Item> items = new ArrayList<>();
        for (int index = 0; index < key.datasets().size(); index++) {
            SqlDataset dataset = key.datasets().get(index);
            boolean visible = index == 0;
            if (System.nanoTime() > budgetEnds) {
                items.add(new Item(dataset.id(), false, visible
                        ? SqlDatasetFeedback.scriptError(OUT_OF_TIME, SqlError.of(SqlErrorCode.TIMEOUT))
                        : SqlDatasetFeedback.hiddenError(OUT_OF_TIME)));
                continue;
            }
            List<SqlScript> setup = setupOf(schema, dataset);
            items.add(gradeDataset(key, dataset, visible, new SqlRunRequest(setup, student, verify,
                    properties.maxGradingRows()), new SqlRunRequest(setup, reference, verify,
                    properties.maxGradingRows())));
        }
        LOG.info("Graded SQL script {} on {} dataset(s): {} correct", student.fingerprint(), items.size(),
                items.stream().filter(Item::correct).count());
        return items;
    }

    private Item gradeDataset(SqlAnswerKey key, SqlDataset dataset, boolean visible, SqlRunRequest student,
            SqlRunRequest reference) {
        SqlRunResult actual = engine.run(student);
        if (!actual.isSuccess()) {
            requireCapacity(actual.failure());
            return new Item(dataset.id(), false, visible
                    ? SqlDatasetFeedback.scriptError(actual.failure().message(), actual.failure().error())
                    : SqlDatasetFeedback.hiddenError(HIDDEN_ERROR));
        }
        SqlRunResult expected = engine.run(reference);
        if (!expected.isSuccess()) {
            requireCapacity(expected.failure());
            LOG.warn("The reference of an SQL challenge failed on dataset {}: {}", dataset.id(),
                    expected.failure().message());
            return new Item(dataset.id(), false, visible
                    ? SqlDatasetFeedback.scriptError(REFERENCE_FAILED, SqlError.of(SqlErrorCode.UNKNOWN))
                    : SqlDatasetFeedback.hiddenError(REFERENCE_FAILED));
        }
        SqlComparison comparison = SqlResultComparator.compare(expected.table(), actual.table(),
                key.compare());
        if (comparison.matches()) {
            return new Item(dataset.id(), true, SqlDatasetFeedback.match());
        }
        // A hidden dataset says only that it differs: no data, no counts, no names.
        return new Item(dataset.id(), false, visible
                ? SqlDatasetFeedback.differs("Your result differs from the expected one: " + comparison.reason(),
                        comparison, expected.table(), actual.table())
                : SqlDatasetFeedback.hiddenDiffers("Your result differs on a hidden dataset"));
    }

    private static List<SqlScript> setupOf(SqlScript schema, SqlDataset dataset) {
        if (dataset.seed() == null || dataset.seed().isBlank()) {
            return List.of(schema);
        }
        return List.of(schema, SqlPolicy.checkSetup(dataset.seed(), SqlLimits.setup()));
    }

    // No capacity is not the fault of the student: the grading is refused so it can be asked again.
    private static void requireCapacity(SqlFailure failure) {
        if (failure.kind() == SqlFailure.Kind.BUSY) {
            throw new SqlUnavailableException(failure.message());
        }
    }

    private static List<Item> allFailed(SqlAnswerKey key, String message, SqlError error) {
        List<Item> items = new ArrayList<>();
        for (int index = 0; index < key.datasets().size(); index++) {
            items.add(new Item(key.datasets().get(index).id(), false, index == 0
                    ? SqlDatasetFeedback.scriptError(message, error)
                    : SqlDatasetFeedback.hiddenError(HIDDEN_ERROR)));
        }
        return items;
    }
}
