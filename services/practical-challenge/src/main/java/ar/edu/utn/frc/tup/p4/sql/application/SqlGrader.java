package ar.edu.utn.frc.tup.p4.sql.application;

import ar.edu.utn.frc.tup.p4.sql.domain.SqlAnswerKey;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlDatasetFeedback;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Academic adapter: execution and comparison are performed exclusively by Sandbox. */
@Component
@SuppressWarnings("PMD.CommentSize")
public class SqlGrader {
    /** Remote execution port. */
    private final SqlExecutionPort executor;

    /** @param remote remote-only SQL port */
    public SqlGrader(SqlExecutionPort remote) {
        executor = remote;
    }

    /** Filtered verdict of one immutable dataset.
     * @param datasetId dataset identity
     * @param correct comparison outcome
     * @param feedback public privacy-filtered feedback
     */
    public record Item(String datasetId, boolean correct, SqlDatasetFeedback feedback) {
    }

    /** Grades exactly the frozen attempt/version supplied by the inline flow.
     * @param context attempt plus grading-version identity
     * @param key frozen answer key
     * @param script frozen answer
     * @return complete remote verdicts; infrastructure failures throw and publish nothing
     */
    public List<Item> grade(String context, SqlAnswerKey key, String script) {
        return executor.grade(context, key, script);
    }

    /**
     * Grades a frozen answer using the persisted attempt owner.
     * @param context attempt plus grading-version identity
     * @param key frozen answer key
     * @param script frozen answer
     * @param organizationId organization owning the attempt
     * @return complete remote verdicts
     */
    public List<Item> grade(String context, SqlAnswerKey key, String script, UUID organizationId) {
        return executor.grade(context, key, script, organizationId);
    }
}
