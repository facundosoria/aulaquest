package ar.edu.utn.frc.tup.p4.reporting.repositories;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the operator scripts of the course ownership reconciliation
 * ({@code docs/operations/course-ownership-reconciliation}) with {@code psql} in a disposable
 * PostgreSQL, as an operator would: the manifest, the read-only preview, the apply and the
 * rollback, with the V181 schema applied on a minimal reporting schema.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Course ownership reconciliation scripts on PostgreSQL")
class CourseOwnershipReconciliationScriptsIntegrationTest {

    /** Organization that owns the wrongly registered course. */
    private static final String ORG = "00000000-0000-4000-8000-000000000001";

    /** Enrollment identifier registered as if it were a course. */
    private static final String BAD = "02f49488-634e-461b-b986-de4127583823";

    /** Cohort the enrollment really belongs to. */
    private static final String COHORT = "ae5f644b-d588-4ccc-bf8a-306a198f3632";

    /** Ingested event that proves the pairing. */
    private static final String EVENT = "f4861886-6fb8-4bf9-9f7d-8ca0bce76358";

    /** Batch of the repair. */
    private static final String BATCH = "00000000-0000-4000-8000-000000000099";

    /** Another organization, for conflicts across tenants. */
    private static final String OTHER_ORG = "00000000-0000-4000-8000-000000000002";

    /** Registration instant of the bad row, as the manifest expects it. */
    private static final String REGISTERED_AT = "2026-11-14T00:29:09.246727Z";

    /** Scripts of the runbook, copied as they are into the container. */
    private static final Path OPERATIONS = Path.of("docs/operations/course-ownership-reconciliation");

    /** Schema change the scripts run against. */
    private static final String MIGRATION = "db/migration/V181__course_organization_invalidation.sql";

    /** Disposable database; every mutation stays inside it. */
    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("postgres:16-alpine"))
            .withCopyFileToContainer(MountableFile.forHostPath(OPERATIONS), "/operations")
            .withCopyFileToContainer(MountableFile.forClasspathResource(MIGRATION), "/migration.sql");

    /** Recreates the minimal reporting schema, the evidence and V181 before each case. */
    @BeforeEach
    void resetSchema() throws Exception {
        sql("""
                DROP SCHEMA IF EXISTS reporting CASCADE;
                CREATE SCHEMA reporting;
                DO $$ BEGIN
                 IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname='backoffice_rls') THEN
                  CREATE ROLE backoffice_rls NOLOGIN;
                 END IF;
                END $$;
                GRANT USAGE ON SCHEMA reporting TO backoffice_rls;
                ALTER DEFAULT PRIVILEGES IN SCHEMA reporting GRANT SELECT ON TABLES TO backoffice_rls;
                CREATE TABLE reporting.course_organization (
                 course_id VARCHAR(64) PRIMARY KEY, organization_id UUID NOT NULL,
                 registered_at TIMESTAMPTZ NOT NULL DEFAULT now());
                CREATE TABLE reporting.ingested_event (
                 id UUID PRIMARY KEY DEFAULT gen_random_uuid(), event_id VARCHAR(100), source_team VARCHAR(50),
                 topic VARCHAR(150), event_type VARCHAR(100), producer VARCHAR(100), organization_id UUID,
                 occurred_at TIMESTAMPTZ DEFAULT now(), received_at TIMESTAMPTZ DEFAULT now(), payload JSONB);
                CREATE TABLE reporting.cohort_roster (course_id VARCHAR(64), organization_id UUID);
                INSERT INTO reporting.course_organization VALUES ('%1$s','%2$s','%3$s');
                INSERT INTO reporting.ingested_event(event_id,source_team,topic,event_type,producer,organization_id,payload)
                 VALUES ('%4$s','T02','courses.events','STUDENT_ENROLLED','tema-02-cursos-matricula','%2$s',
                 '{"enrollment_id":"%1$s","course_cohort_id":"%5$s"}');
                \\i /migration.sql
                """.formatted(BAD, ORG, REGISTERED_AT, EVENT, COHORT));
    }

    @Test
    @DisplayName("The preview reads only and the schema change backfills nothing")
    void preview_candidate_isReadOnly() throws Exception {
        // GIVEN / WHEN
        String[] fields = previewFields();

        // THEN
        assertThat(Arrays.copyOfRange(fields, 0, 4))
                .containsExactly(BAD, ORG, "2026-11-14 00:29:09.246727+00", "");
        assertThat(fields[4]).isEqualTo("{" + COHORT + "}");
        assertThat(fields[5]).isEqualTo("{" + EVENT + "}");
        assertThat(Arrays.copyOfRange(fields, 6, 8)).containsExactly("f", "f");
        assertThat(fields[8]).contains("CANDIDATE_ONLY");
        assertUntouched();
    }

    @Test
    @DisplayName("The preview shows an enrollment paired with two cohorts as ambiguous")
    void preview_twoCohorts_isAmbiguous() throws Exception {
        // GIVEN
        String alternate = "00000000-0000-4000-8000-000000000077";
        secondEvent(alternate);

        // WHEN
        String[] fields = previewFields();

        // THEN
        assertThat(fields[4]).contains(COHORT, alternate);
        assertThat(fields[5]).contains(EVENT, "second");
        assertThat(Arrays.copyOfRange(fields, 6, 8)).containsExactly("t", "f");
        assertThat(fields[8]).contains("CANDIDATE_ONLY");
        assertUntouched();
    }

    @Test
    @DisplayName("The preview shows a camelCase alias that disagrees with the snake_case field")
    void preview_conflictingAlias_isFlagged() throws Exception {
        // GIVEN
        conflictingAlias();

        // WHEN
        String[] fields = previewFields();

        // THEN
        assertThat(fields[4]).isEqualTo("{" + COHORT + "}");
        assertThat(fields[5]).isEqualTo("{" + EVENT + "}");
        assertThat(Arrays.copyOfRange(fields, 6, 8)).containsExactly("f", "t");
        assertThat(fields[8]).contains("CANDIDATE_ONLY");
        assertUntouched();
    }

    @Test
    @DisplayName("Apply and rollback are idempotent, and a rolled back batch cannot be applied again")
    void applyAndRollback_replayed_areIdempotent() throws Exception {
        // GIVEN / WHEN
        apply("", true);
        apply("", true);

        // THEN
        assertThat(single("SELECT count(*) FROM reporting.course_organization_repair;")).isEqualTo("1");
        assertThat(single("SELECT course_id FROM reporting.course_organization WHERE invalidated_at IS NULL;"))
                .isEqualTo(COHORT);

        // WHEN
        rollback(true);
        rollback(true);

        // THEN
        assertThat(single("SELECT count(*) FROM reporting.course_organization WHERE invalidated_at IS NULL;"))
                .isEqualTo("2");
        assertThat(single("SELECT count(*) FROM reporting.course_organization_repair "
                + "WHERE restored_at IS NOT NULL;")).isEqualTo("1");
        apply("", false);
    }

    @Test
    @DisplayName("An unapproved candidate aborts")
    void apply_unapproved_aborts() throws Exception {
        sql(manifest("", BAD, EVENT, "false") + "\\i /operations/apply.sql\n", false);
        assertUntouched();
    }

    @Test
    @DisplayName("A source event that does not exist aborts")
    void apply_missingSourceEvent_aborts() throws Exception {
        sql(manifest("", BAD, "00000000-0000-4000-8000-000000000088", "true")
                + "\\i /operations/apply.sql\n", false);
        assertUntouched();
    }

    @Test
    @DisplayName("A registration instant that changed since the review aborts")
    void apply_staleTimestamp_aborts() throws Exception {
        apply("UPDATE course_ownership_manifest SET expected_registered_at='2020-01-01Z';", false);
        assertUntouched();
    }

    @Test
    @DisplayName("A manifest of another organization aborts")
    void apply_wrongOrganization_aborts() throws Exception {
        apply("UPDATE course_ownership_manifest SET organization_id='" + OTHER_ORG + "';", false);
        assertUntouched();
    }

    @Test
    @DisplayName("A cohort already owned by another organization aborts")
    void apply_conflictingCorrectOwner_aborts() throws Exception {
        sql("INSERT INTO reporting.course_organization(course_id,organization_id) VALUES ('"
                + COHORT + "', '" + OTHER_ORG + "');");
        apply("", false);
        assertUntouched();
    }

    @Test
    @DisplayName("Evidence that pairs the enrollment with two cohorts aborts")
    void apply_ambiguousEvidence_aborts() throws Exception {
        secondEvent("00000000-0000-4000-8000-000000000077");
        apply("", false);
        assertUntouched();
    }

    @Test
    @DisplayName("An identifier that a roster really uses aborts")
    void apply_legitimateReference_aborts() throws Exception {
        sql("INSERT INTO reporting.cohort_roster VALUES ('" + BAD + "','" + ORG + "');");
        apply("", false);
        assertUntouched();
    }

    @Test
    @DisplayName("A batch with one invalid row changes nothing")
    void apply_invalidBatch_isAtomic() throws Exception {
        apply("INSERT INTO course_ownership_manifest SELECT '00000000-0000-4000-8000-000000000066',"
                + "organization_id,expected_registered_at,correct_cohort_id,source_event_id,approved,"
                + "courses_checked,references_checked,review_reference FROM course_ownership_manifest;", false);
        assertUntouched();
    }

    @Test
    @DisplayName("Reusing a batch with another manifest, or rolling back a diverged row, is rejected")
    void applyAndRollback_divergedBatch_areRejected() throws Exception {
        apply("", true);
        apply("UPDATE course_ownership_manifest SET review_reference='changed approval';", false);
        sql("UPDATE reporting.course_organization SET invalidation_reason='OTHER_REASON' WHERE course_id='"
                + BAD + "';");
        rollback(false);
    }

    @Test
    @DisplayName("The repair journal is not readable by the reporting role")
    void journal_reportingRole_cannotReadIt() throws Exception {
        assertThat(single("SELECT has_table_privilege('backoffice_rls',"
                + "'reporting.course_organization_repair','SELECT');")).isEqualTo("f");
    }

    @Test
    @DisplayName("Two identical applies at once are serialized into one repair")
    void apply_concurrentIdentical_serializes() throws Exception {
        // GIVEN / WHEN
        CompletableFuture<ExecResult> first = CompletableFuture.supplyAsync(() -> applyQuietly());
        CompletableFuture<ExecResult> second = CompletableFuture.supplyAsync(() -> applyQuietly());

        // THEN
        assertThat(List.of(first.join().getExitCode(), second.join().getExitCode())).containsExactly(0, 0);
        assertThat(single("SELECT count(*) FROM reporting.course_organization_repair;")).isEqualTo("1");
    }

    @Test
    @DisplayName("A manifest whose bad and replacement identifiers overlap aborts")
    void apply_overlappingSets_aborts() throws Exception {
        apply("INSERT INTO course_ownership_manifest SELECT '" + COHORT + "',organization_id,"
                + "expected_registered_at,'00000000-0000-4000-8000-000000000055',source_event_id,approved,"
                + "courses_checked,references_checked,review_reference FROM course_ownership_manifest;", false);
        assertUntouched();
    }

    @Test
    @DisplayName("The same replacement in two organizations aborts")
    void apply_sameReplacementInTwoOrganizations_aborts() throws Exception {
        apply("INSERT INTO course_ownership_manifest SELECT '00000000-0000-4000-8000-000000000066','"
                + OTHER_ORG + "',expected_registered_at,correct_cohort_id,source_event_id,approved,"
                + "courses_checked,references_checked,review_reference FROM course_ownership_manifest;", false);
        assertUntouched();
    }

    @Test
    @DisplayName("A camelCase alias that disagrees aborts")
    void apply_conflictingAlias_aborts() throws Exception {
        conflictingAlias();
        apply("", false);
        assertUntouched();
    }

    @Test
    @DisplayName("An operator without BYPASSRLS is rejected, even if RLS hides the references")
    void apply_operatorWithoutBypassRls_isRejected() throws Exception {
        // GIVEN: a reference of another tenant, hidden from the operator by row level security
        sql("""
                CREATE ROLE limited_repair NOLOGIN;
                GRANT USAGE ON SCHEMA reporting TO limited_repair;
                GRANT ALL ON ALL TABLES IN SCHEMA reporting TO limited_repair;
                INSERT INTO reporting.cohort_roster VALUES ('%s','%s');
                ALTER TABLE reporting.cohort_roster ENABLE ROW LEVEL SECURITY;
                ALTER TABLE reporting.cohort_roster FORCE ROW LEVEL SECURITY;
                CREATE POLICY tenant_only ON reporting.cohort_roster
                 USING (organization_id::text=current_setting('app.current_organization',true));
                """.formatted(BAD, OTHER_ORG));
        String hidden = sql("SET ROLE limited_repair; SET app.current_organization='" + ORG
                + "'; SELECT count(*) FROM reporting.cohort_roster;").getStdout().trim();
        assertThat(hidden.substring(hidden.lastIndexOf('\n') + 1)).isEqualTo("0");

        // WHEN
        ExecResult result = sql("SET ROLE limited_repair;\n" + manifest("", BAD, EVENT, "true")
                + "\\i /operations/apply.sql\n", false);

        // THEN
        assertThat(result.getStderr()).contains("BYPASSRLS operator");
        assertUntouched();
    }

    @Test
    @DisplayName("Apply requires the authoritative check against Courses")
    void apply_withoutCoursesCheck_aborts() throws Exception {
        apply("UPDATE course_ownership_manifest SET courses_checked=false;", false);
        assertUntouched();
    }

    @Test
    @DisplayName("An event of another type is not evidence for the repair")
    void apply_wrongEventType_aborts() throws Exception {
        sql("UPDATE reporting.ingested_event SET event_type='OTHER_EVENT';");
        apply("", false);
        assertUntouched();
    }

    @Test
    @DisplayName("The schema rejects half of the invalidation metadata")
    void schema_partialInvalidation_isRejected() throws Exception {
        sql("UPDATE reporting.course_organization SET invalidated_at=now() WHERE course_id='" + BAD + "';",
                false);
        assertUntouched();
    }

    // The reviewed manifest of the bad row, plus any change a case makes.
    private static String manifest(final String overrides, final String bad, final String event,
                                   final String approved) {
        return """
                \\set batch_id '%s'
                \\i /operations/manifest.sql
                INSERT INTO course_ownership_manifest
                 (bad_course_id,organization_id,expected_registered_at,correct_cohort_id,source_event_id,
                 approved,courses_checked,references_checked,review_reference)
                 VALUES ('%s','%s','%s','%s','%s',
                 %s,true,true,'fixture approval and authoritative Courses check');
                %s
                """.formatted(BATCH, bad, ORG, REGISTERED_AT, COHORT, event, approved, overrides);
    }

    private ExecResult apply(final String overrides, final boolean succeeds) throws Exception {
        return sql(manifest(overrides, BAD, EVENT, "true") + "\\i /operations/apply.sql\n", succeeds);
    }

    private ExecResult applyQuietly() {
        try {
            return run(manifest("", BAD, EVENT, "true") + "\\i /operations/apply.sql\n");
        } catch (IOException | InterruptedException failed) {
            throw new IllegalStateException(failed);
        }
    }

    private ExecResult rollback(final boolean succeeds) throws Exception {
        return sql("\\set batch_id '" + BATCH + "'\n\\i /operations/rollback.sql\n", succeeds);
    }

    private String[] previewFields() throws Exception {
        String output = sql("\\set organization_id '" + ORG + "'\n\\i /operations/preview.sql\n").getStdout();
        List<String[]> rows = output.lines().filter(line -> line.startsWith(BAD + "|"))
                .map(line -> line.split("\\|", -1)).toList();
        assertThat(rows).as(output).hasSize(1);
        assertThat(rows.getFirst()).as(output).hasSize(9);
        return rows.getFirst();
    }

    private void secondEvent(final String cohort) throws Exception {
        sql("INSERT INTO reporting.ingested_event(event_id,source_team,topic,event_type,producer,"
                + "organization_id,payload) VALUES ('second','T02','courses.events','STUDENT_ENROLLED',"
                + "'tema-02-cursos-matricula','" + ORG + "', '{\"enrollment_id\":\"" + BAD
                + "\",\"course_cohort_id\":\"" + cohort + "\"}');");
    }

    private void conflictingAlias() throws Exception {
        sql("UPDATE reporting.ingested_event SET payload=payload || "
                + "'{\"courseCohortId\":\"00000000-0000-4000-8000-000000000055\"}'::jsonb;");
    }

    private void assertUntouched() throws Exception {
        assertThat(single("SELECT count(*) FROM reporting.course_organization WHERE invalidated_at IS NOT NULL;"))
                .isEqualTo("0");
        assertThat(single("SELECT count(*) FROM reporting.course_organization_repair;")).isEqualTo("0");
    }

    private String single(final String statement) throws Exception {
        return sql(statement).getStdout().trim();
    }

    private ExecResult sql(final String statement) throws Exception {
        return sql(statement, true);
    }

    // Runs a psql session and checks it ended as the case expects.
    private ExecResult sql(final String statement, final boolean succeeds) throws Exception {
        ExecResult result = run(statement);
        if (succeeds) {
            assertThat(result.getExitCode()).as(result.getStderr()).isZero();
        } else {
            assertThat(result.getExitCode()).as("Expected the script to reject the fixture").isNotZero();
        }
        return result;
    }

    // Each session reads its own file, so two can run at once.
    private static ExecResult run(final String statement) throws IOException, InterruptedException {
        String file = "/tmp/session-" + UUID.randomUUID() + ".sql";
        POSTGRES.copyFileToContainer(Transferable.of(statement), file);
        return POSTGRES.execInContainer("psql", "-X", "-U", POSTGRES.getUsername(), "-d",
                POSTGRES.getDatabaseName(), "-v", "ON_ERROR_STOP=1", "-At", "-f", file);
    }
}
