package ar.edu.utn.frc.tup.p4.migrations;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Reads the V21 script as text, so the shape of the saved templates is
 * checked on every run, with or without Docker. The behavior on a real
 * PostgreSQL is covered in ReportTemplateMigrationIntegrationTest.
 */
class ReportTemplateMigrationScriptTest {

    /** Location of the migration on the classpath. */
    private static final String SCRIPT = "db/migration/V21__reporting_report_template.sql";

    /** Script in lower case, without comments and with single spaces. */
    private static String sql;

    /**
     * Loads the script and normalizes it, dropping the comments.
     *
     * @throws IOException if the script cannot be read
     */
    @BeforeAll
    static void loadScript() throws IOException {
        try (InputStream in = ReportTemplateMigrationScriptTest.class.getClassLoader()
                .getResourceAsStream(SCRIPT)) {
            assertNotNull(in, "Missing migration " + SCRIPT);
            String raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            sql = raw.replaceAll("--[^\\r\\n]*", " ")
                    .toLowerCase(Locale.ROOT)
                    .replaceAll("\\s+", " ");
        }
    }

    @Test
    @DisplayName("V21 creates reporting.report_template")
    void script_v21_createsTheTemplateTable() {
        // GIVEN: the normalized V21 script
        String expected = "create table if not exists reporting.report_template";

        // WHEN
        boolean createsTable = sql.contains(expected);

        // THEN
        assertTrue(createsTable, "V21 must create reporting.report_template");
    }

    @Test
    @DisplayName("V21 declares the owner, the name, the course, the JSON definition and the favorite flag")
    void script_v21_declaresEveryColumn() {
        // GIVEN
        List<String> columns = List.of("id", "owner_id", "name", "course_id", "config", "is_favorite");

        // WHEN
        List<String> missing = columns.stream()
                .filter(column -> !sql.contains(" " + column + " "))
                .toList();

        // THEN
        assertTrue(missing.isEmpty(), "Missing columns " + missing);
    }

    @Test
    @DisplayName("The definition is a JSON document that cannot be null")
    void script_v21_keepsTheDefinitionAsNotNullJsonb() {
        // GIVEN: the normalized V21 script
        String expected = " config jsonb not null";

        // WHEN
        boolean declaresJsonb = sql.contains(expected);

        // THEN
        assertTrue(declaresJsonb, "V21 must declare config as jsonb not null");
    }

    @Test
    @DisplayName("A new template is not a favorite")
    void script_v21_favoriteDefaultsToFalse() {
        // GIVEN: the normalized V21 script
        String expected = "is_favorite boolean not null default false";

        // WHEN
        boolean defaultsToFalse = sql.contains(expected);

        // THEN
        assertTrue(defaultsToFalse, "V21 must default is_favorite to false");
    }

    @Test
    @DisplayName("The database stamps when a template was created and when it last changed")
    void script_v21_stampsTheCreationAndTheLastChange() {
        // GIVEN
        List<String> expectedColumns = List.of("created_at timestamptz not null default now()",
                "updated_at timestamptz not null default now()");

        // WHEN
        List<String> missing = expectedColumns.stream().filter(column -> !sql.contains(column)).toList();

        // THEN
        assertTrue(missing.isEmpty(), "Missing columns " + missing);
    }

    @Test
    @DisplayName("The owner and the name cannot be blank")
    void script_v21_rejectsBlankOwnerAndName() {
        // GIVEN
        List<String> expectedChecks = List.of("check (btrim(owner_id) <> '')", "check (btrim(name) <> '')");

        // WHEN
        List<String> missing = expectedChecks.stream().filter(check -> !sql.contains(check)).toList();

        // THEN
        assertTrue(missing.isEmpty(), "Missing checks " + missing);
    }

    @Test
    @DisplayName("No course may be called ALL, the marker of the platform scope, and a course is never blank")
    void script_v21_rejectsTheScopeMarkerAndABlankCourse() {
        // GIVEN
        List<String> expectedChecks = List.of("check (course_id is null or course_id <> 'all')",
                "check (course_id is null or btrim(course_id) <> '')");

        // WHEN
        List<String> missing = expectedChecks.stream().filter(check -> !sql.contains(check)).toList();

        // THEN
        assertTrue(missing.isEmpty(), "Missing checks " + missing);
    }

    @Test
    @DisplayName("The templates of an owner are found by an index")
    void script_v21_indexesTheOwner() {
        // GIVEN: the normalized V21 script
        String expected = "on reporting.report_template (owner_id)";

        // WHEN
        boolean indexesOwner = sql.contains(expected);

        // THEN
        assertTrue(indexesOwner, "V21 must index owner_id");
    }
}
