package ar.edu.utn.frc.tup.p4.sql.application;

import ar.edu.utn.frc.tup.p4.sql.domain.SqlAnswerKey;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlTableView;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlRunResponse;
import java.util.List;
import java.util.UUID;

/** Remote-only SQL work. Implementations must never execute exercise SQL in Practical. */
@SuppressWarnings("PMD.CommentSize")
public interface SqlExecutionPort {
    /** Certifies all reference datasets.
     * @param key authoritative exercise
     * @return teacher-only structural/executable problems
     */
    List<String> certify(SqlAnswerKey key);

    /** Tenant-aware certification; legacy adapters can delegate while remote clients send the owner.
     * @param key authoritative exercise
     * @param organizationId persisted owner of the exercise
     * @return teacher-only structural/executable problems
     */
    default List<String> certify(SqlAnswerKey key, UUID organizationId) {
        return certify(key);
    }

    /** Reads only the visible dataset's catalog.
     * @param version immutable version identity
     * @param key authoritative exercise
     * @return visible tables
     */
    List<SqlTableView> tables(String version, SqlAnswerKey key);

    /** Tenant-aware catalog read.
     * @param version immutable version identity
     * @param key authoritative exercise
     * @param organizationId persisted owner of the exercise
     * @return visible tables
     */
    default List<SqlTableView> tables(String version, SqlAnswerKey key, UUID organizationId) {
        return tables(version, key);
    }

    /** Tries an answer without closing the attempt.
     * @param context attempt and version identity
     * @param key authoritative exercise
     * @param script submitted trial text
     * @return existing public trial result
     */
    SqlRunResponse preview(String context, SqlAnswerKey key, String script);

    /** Tenant-aware visible run.
     * @param context attempt and version identity
     * @param key authoritative exercise
     * @param script submitted trial text
     * @param organizationId persisted owner of the exercise
     * @return existing public trial result
     */
    default SqlRunResponse preview(String context, SqlAnswerKey key, String script, UUID organizationId) {
        return preview(context, key, script);
    }

    /** Grades one frozen answer against every dataset.
     * @param context frozen attempt and grading-version identity
     * @param key authoritative exercise
     * @param script frozen answer
     * @return complete, already privacy-filtered verdicts
     */
    List<SqlGrader.Item> grade(String context, SqlAnswerKey key, String script);

    /** Tenant-aware grading call.
     * @param context frozen attempt and grading-version identity
     * @param key authoritative exercise
     * @param script frozen answer
     * @param organizationId persisted owner of the exercise
     * @return complete, already privacy-filtered verdicts
     */
    default List<SqlGrader.Item> grade(String context, SqlAnswerKey key, String script, UUID organizationId) {
        return grade(context, key, script);
    }

    /** Stops previews for this owned attempt/version, never official grading.
     * @param context authoritative attempt and version identity
     */
    void cancelVisible(String context);

    /** Tenant-aware cancellation.
     * @param context authoritative attempt and version identity
     * @param organizationId persisted owner of the exercise
     */
    default void cancelVisible(String context, UUID organizationId) {
        cancelVisible(context);
    }
}
