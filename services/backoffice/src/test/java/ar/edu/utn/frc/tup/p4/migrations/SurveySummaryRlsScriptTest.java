package ar.edu.utn.frc.tup.p4.migrations;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Reads the V28 script as text, so the row level security of the survey
 * summary is checked on every run, with or without Docker. The behavior on a
 * real PostgreSQL is covered in SurveySummaryRlsIntegrationTest.
 */
class SurveySummaryRlsScriptTest {

    /** Location of the migration on the classpath. */
    private static final String SCRIPT = "db/migration/V28__reporting_survey_summary_rls.sql";

    /** The condition of V20: the course of the transaction, or ALL for the platform. */
    private static final String COURSE_CONDITION =
            "current_setting('app.current_course', true) in (course_id, 'all')";

    /** Script in lower case, without comments and with single spaces. */
    private static String sql;

    /**
     * Loads the script and normalizes it, dropping the comments.
     *
     * @throws IOException if the script cannot be read
     */
    @BeforeAll
    static void loadScript() throws IOException {
        try (InputStream in = SurveySummaryRlsScriptTest.class.getClassLoader()
                .getResourceAsStream(SCRIPT)) {
            assertNotNull(in, "Missing migration " + SCRIPT);
            String raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            sql = raw.replaceAll("--[^\\r\\n]*", " ")
                    .toLowerCase(Locale.ROOT)
                    .replaceAll("\\s+", " ");
        }
    }

    @Test
    @DisplayName("V28 enables row level security on reporting.survey_summary")
    void script_v28_enablesRowLevelSecurity() {
        // GIVEN: the normalized V28 script
        String expected = "alter table reporting.survey_summary enable row level security";

        // WHEN
        boolean enables = sql.contains(expected);

        // THEN
        assertTrue(enables, "V28 must enable RLS on reporting.survey_summary");
    }

    @Test
    @DisplayName("V28 forces the policy on the table owner too, as V20 does")
    void script_v28_forcesRowLevelSecurity() {
        // GIVEN: the normalized V28 script
        String expected = "alter table reporting.survey_summary force row level security";

        // WHEN
        boolean forces = sql.contains(expected);

        // THEN
        assertTrue(forces, "V28 must force RLS: the owner would otherwise read every course");
    }

    @Test
    @DisplayName("V28 creates the policy by course on reporting.survey_summary")
    void script_v28_createsThePolicyByCourse() {
        // GIVEN: the normalized V28 script
        String expected = "create policy survey_summary_by_course on reporting.survey_summary";

        // WHEN
        boolean createsPolicy = sql.contains(expected);

        // THEN
        assertTrue(createsPolicy, "V28 must create the policy survey_summary_by_course");
    }

    @Test
    @DisplayName("The policy reads and writes only the course of the transaction, or every course for ALL")
    void script_v28_policyMatchesTheCourseOfTheTransaction() {
        // GIVEN: the same condition V20 uses, once to read and once to write
        String using = "using (" + COURSE_CONDITION + ")";
        String withCheck = "with check (" + COURSE_CONDITION + ")";

        // WHEN
        boolean hasUsing = sql.contains(using);
        boolean hasWithCheck = sql.contains(withCheck);

        // THEN
        assertTrue(hasUsing, "The policy must filter the rows that are read");
        assertTrue(hasWithCheck, "The policy must also check the rows that are written");
    }
}
