package ar.edu.utn.frc.tup.p4.workspace.infrastructure;

import lombok.RequiredArgsConstructor;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Exact read of the persisted preview snapshot repositories used to authorize
 * a read-only token. Both preview jobs record the source platform repository
 * and the immutable snapshot commit before the Sandbox handoff, so a request
 * that matches a recorded {@code owner/name} is tied to a persisted preview
 * cohort. The query never trusts a repository supplied by the caller and never
 * uses an organization allowlist: the caller resolves each returned cohort and
 * must prove that all of them agree on the same trusted configuration.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class PreviewSnapshotAuthorizationQuery {

    /** Exact, case-insensitive lookup over both preview snapshot registrations. */
    private static final String COHORT_IDS_BY_SNAPSHOT_REPOSITORY = """
            SELECT DISTINCT cohort_id FROM (
                SELECT course_cohort_id AS cohort_id FROM bug_fix_previews
                WHERE lower(snapshot_repo) = lower(?)
                  AND snapshot_repo IS NOT NULL
                  AND snapshot_sha IS NOT NULL
                  AND snapshot_sha <> ''
                UNION
                SELECT course_cohort_id AS cohort_id FROM refactoring_previews
                WHERE lower(snapshot_repo) = lower(?)
                  AND snapshot_repo IS NOT NULL
                  AND snapshot_sha IS NOT NULL
                  AND snapshot_sha <> ''
            ) preview_snapshot_cohorts
            """;

    /** JDBC access to the preview tables. */
    private final JdbcTemplate jdbcTemplate;

    /**
     * Lists the distinct preview cohorts that registered one exact snapshot
     * repository. A repository without a snapshot commit is excluded: it was
     * not recorded before a handoff and cannot prove the source snapshot exists.
     * @param repository the persisted {@code owner/name} of the snapshot repository
     * @return the distinct cohort ids, possibly containing {@code null} for a legacy preview
     */
    public List<String> findCohortIdsBySnapshotRepository(String repository) {
        return jdbcTemplate.query(COHORT_IDS_BY_SNAPSHOT_REPOSITORY,
                (resultSet, rowNumber) -> resultSet.getString(1), repository, repository);
    }
}
