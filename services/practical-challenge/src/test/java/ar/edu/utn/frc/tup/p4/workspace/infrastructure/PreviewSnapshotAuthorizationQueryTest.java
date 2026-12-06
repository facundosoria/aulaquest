package ar.edu.utn.frc.tup.p4.workspace.infrastructure;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exact preview snapshot-repository lookup used by the read-token
 * authorization. An isolated H2 schema carries only the columns the query
 * reads, so no production consumer or preview job is involved.
 */
class PreviewSnapshotAuthorizationQueryTest {

    private static final String DATABASE = "jdbc:h2:mem:preview-token-authorization;DB_CLOSE_DELAY=-1";
    private static final String REPOSITORY = "cohort-org/regrades";
    private static final String SHA = "a".repeat(40);

    private JdbcTemplate jdbc;
    private PreviewSnapshotAuthorizationQuery query;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(DATABASE, "sa", "");
        dataSource.setDriverClassName("org.h2.Driver");
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("DROP TABLE IF EXISTS bug_fix_previews");
        jdbc.execute("DROP TABLE IF EXISTS refactoring_previews");
        createPreviewTable("bug_fix_previews");
        createPreviewTable("refactoring_previews");
        query = new PreviewSnapshotAuthorizationQuery(jdbc);
    }

    @Test
    void returnsDistinctCohortsFromBothPreviewTablesIgnoringCase() {
        preview("bug_fix_previews", "bug-1", "cohort-1", "Cohort-Org/regrades", SHA);
        preview("bug_fix_previews", "bug-2", "cohort-1", "cohort-org/REGRADES", SHA);
        preview("refactoring_previews", "ref-1", "cohort-2", "COHORT-ORG/regrades", SHA);
        preview("refactoring_previews", "ref-2", "cohort-2", REPOSITORY, SHA);

        assertThat(query.findCohortIdsBySnapshotRepository(REPOSITORY))
                .containsExactlyInAnyOrder("cohort-1", "cohort-2");
    }

    @Test
    void requiresBothTheRepositoryAndTheSnapshotCommit() {
        preview("bug_fix_previews", "bug-null-sha", "cohort-1", REPOSITORY, null);
        preview("bug_fix_previews", "bug-empty-sha", "cohort-1", REPOSITORY, "");
        preview("refactoring_previews", "ref-null-repo", "cohort-1", null, SHA);
        preview("refactoring_previews", "ref-empty-repo", "cohort-1", "", SHA);

        assertThat(query.findCohortIdsBySnapshotRepository(REPOSITORY)).isEmpty();
    }

    @Test
    void doesNotMatchAnotherRepositoryOrOwner() {
        preview("bug_fix_previews", "bug-1", "cohort-1", "other-org/regrades", SHA);
        preview("refactoring_previews", "ref-1", "cohort-1", "cohort-org/other", SHA);

        assertThat(query.findCohortIdsBySnapshotRepository(REPOSITORY)).isEmpty();
    }

    @Test
    void keepsNullCohortsSoTheServiceCanFailClosed() {
        preview("bug_fix_previews", "legacy", null, REPOSITORY, SHA);

        List<String> cohorts = query.findCohortIdsBySnapshotRepository(REPOSITORY);

        assertThat(cohorts).hasSize(1);
        assertThat(cohorts.getFirst()).isNull();
    }

    @Test
    void returnsEmptyWithoutAPersistedPreviewSnapshot() {
        assertThat(query.findCohortIdsBySnapshotRepository(REPOSITORY)).isEmpty();
    }

    private void createPreviewTable(String table) {
        jdbc.execute("CREATE TABLE " + table + " (preview_id VARCHAR(36) PRIMARY KEY, "
                + "course_cohort_id VARCHAR(36), snapshot_repo VARCHAR(255), snapshot_sha VARCHAR(64))");
    }

    private void preview(String table, String previewId, String cohortId, String repository, String sha) {
        jdbc.update("INSERT INTO " + table
                        + " (preview_id, course_cohort_id, snapshot_repo, snapshot_sha) VALUES (?, ?, ?, ?)",
                previewId, cohortId, repository, sha);
    }
}
