package ar.edu.utn.frc.tup.p4.sql.engine;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the SQL challenges, under {@code app.sql}. The feature is off
 * by default, like the languages that are not confirmed yet.
 * @param enabled whether SQL_QUERY challenges can be created and opened
 * @param poolSize executions that may run at the same time
 * @param queueCapacity executions that may wait for a free slot
 * @param queueWaitMs longest wait for a free slot, in milliseconds
 * @param timeoutMs longest run of one execution, in milliseconds
 * @param gradingBudgetMs longest total time spent grading one submission, in milliseconds
 * @param killGraceMs wait between the cancellation of a statement and the closing of its database
 * @param maxAllocationMb memory one execution may allocate before it is stopped, in megabytes
 * @param maxRunRows rows returned to the student by a trial run
 * @param maxGradingRows rows read from a result when grading
 * @param maxCells cells (rows by columns) read from a result
 * @param maxValueChars longest value kept from a result, in characters
 * @param runsPerMinute trial runs one student may start each minute
 * @param zombieLimit stuck executions tolerated before new ones are refused
 * @param maxConcurrentPerStudent executions one student may have in flight at the same time
 */
@ConfigurationProperties(prefix = "app.sql")
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
public record SqlProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("4") int poolSize,
        @DefaultValue("16") int queueCapacity,
        @DefaultValue("5000") long queueWaitMs,
        @DefaultValue("3000") long timeoutMs,
        @DefaultValue("10000") long gradingBudgetMs,
        @DefaultValue("300") long killGraceMs,
        @DefaultValue("128") long maxAllocationMb,
        @DefaultValue("200") int maxRunRows,
        @DefaultValue("1000") int maxGradingRows,
        @DefaultValue("20000") int maxCells,
        @DefaultValue("1000") int maxValueChars,
        @DefaultValue("30") int runsPerMinute,
        @DefaultValue("8") int zombieLimit,
        @DefaultValue("2") int maxConcurrentPerStudent) {

    /**
     * Validates the settings at startup.
     */
    public SqlProperties {
        if (poolSize < 1 || queueCapacity < 0 || timeoutMs < 1 || gradingBudgetMs < 1 || maxAllocationMb < 1
                || maxRunRows < 1 || maxGradingRows < 1 || maxCells < 1 || maxValueChars < 1
                || runsPerMinute < 1 || zombieLimit < 1 || maxConcurrentPerStudent < 1 || killGraceMs < 0
                || queueWaitMs < 0) {
            throw new IllegalArgumentException("app.sql limits must be positive");
        }
    }
}
