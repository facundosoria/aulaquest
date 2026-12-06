package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("Unit tests for ExportFileNames")
class ExportFileNamesTest {

    private static final String TIMESTAMP = "20261008_120000";

    static Stream<Arguments> slugs() {
        return Stream.of(
                Arguments.of("Programación IV 2026", "programacion-iv-2026"),
                Arguments.of("Año Ñandú", "ano-nandu"),
                Arguments.of("  Algoritmos  &  Estructuras!!  ", "algoritmos-estructuras"),
                Arguments.of("evil\"; filename=\"x.exe", "evil-filename-x-exe"),
                Arguments.of("a\r\nSet-Cookie: x=1", "a-set-cookie-x-1"),
                Arguments.of("../../etc/passwd", "etc-passwd"),
                Arguments.of("C:\\Windows\\System32", "c-windows-system32"),
                Arguments.of("数学", ""),
                Arguments.of("***", ""),
                Arguments.of("   ", ""),
                Arguments.of(null, ""),
                Arguments.of("a".repeat(100), "a".repeat(40)),
                Arguments.of("a".repeat(39) + " bbbb", "a".repeat(39)));
    }

    @ParameterizedTest(name = "[{0}] gives [{1}]")
    @MethodSource("slugs")
    @DisplayName("slug keeps ASCII letters, digits and single hyphens, up to 40 characters")
    void slug_anyText_givesSafeFragment(String text, String expected) {
        // GIVEN / WHEN
        String slug = ExportFileNames.slug(text);

        // THEN
        assertEquals(expected, slug);
    }

    @Test
    @DisplayName("fileName puts the type, the course fragment and the moment between underscores")
    void fileName_withCourseSlug_includesIt() {
        // GIVEN / WHEN
        String name = ExportFileNames.fileName(ExportType.COHORT_SUMMARY, "csv", "programacion-iv", TIMESTAMP);

        // THEN
        assertEquals("export_cohort_summary_programacion-iv_20261008_120000.csv", name);
    }

    @Test
    @DisplayName("fileName with PDF format gives .pdf extension")
    void fileName_withPdfFormat_givesPdfExtension() {
        // GIVEN / WHEN
        String name = ExportFileNames.fileName(ExportType.PARAMETERS_AUDIT, "pdf",
                "", TIMESTAMP);

        // THEN
        assertEquals("export_parameters_audit_20261008_120000.pdf", name);
    }

    @Test
    @DisplayName("fileName with XLSX format gives .xlsx extension")
    void fileName_withXlsxFormat_givesXlsxExtension() {
        // GIVEN / WHEN
        String name = ExportFileNames.fileName(ExportType.STUDENTS_AT_RISK, "xlsx",
                "programacion-iv", TIMESTAMP);

        // THEN
        assertEquals("export_students_at_risk_programacion-iv_20261008_120000.xlsx", name);
    }

    @ParameterizedTest(name = "[{0}] leaves no course fragment")
    @MethodSource("noCourseSlugs")
    @DisplayName("fileName leaves the course out when there is no fragment")
    void fileName_withoutCourseSlug_leavesItOut(String courseSlug) {
        // GIVEN / WHEN
        String name = ExportFileNames.fileName(ExportType.DYNAMIC_METRICS, "csv", courseSlug, TIMESTAMP);

        // THEN
        assertEquals("export_dynamic_metrics_20261008_120000.csv", name);
    }

    static Stream<Arguments> noCourseSlugs() {
        return Stream.of(Arguments.of((String) null), Arguments.of(""));
    }

    @ParameterizedTest(name = "[{0}] is served as [{1}]")
    @MethodSource("headerNames")
    @DisplayName("safeForHeader replaces every character that could break a header")
    void safeForHeader_anyName_keepsOnlySafeCharacters(String stored, String expected) {
        // GIVEN / WHEN
        String safe = ExportFileNames.safeForHeader(stored);

        // THEN
        assertEquals(expected, safe);
    }

    static Stream<Arguments> headerNames() {
        return Stream.of(
                Arguments.of("test.csv", "test.csv"),
                Arguments.of("export_cohort_summary_prog-iv_20261008_120000.csv",
                        "export_cohort_summary_prog-iv_20261008_120000.csv"),
                Arguments.of("evil\"\r\nX: y.csv", "evil___X__y.csv"),
                Arguments.of("../a b.csv", ".._a_b.csv"),
                Arguments.of("Informe año.csv", "Informe_a_o.csv"),
                Arguments.of(null, "export.csv"),
                Arguments.of("   ", "export.csv"));
    }

    @Test
    @DisplayName("safeForHeader never lets a quote, a line break or a semicolon through")
    void safeForHeader_dangerousCharacters_areGone() {
        // GIVEN
        String stored = "a\"b\rc\nd;e\\f/g.csv";

        // WHEN
        String safe = ExportFileNames.safeForHeader(stored);

        // THEN
        assertTrue(safe.matches("[A-Za-z0-9._-]+"), safe + " has an unsafe character");
    }

    @Test
    @DisplayName("kpiFileName names the CSAT KPI file with the course slug and the writer extension")
    void kpiFileName_withCourseSlug_includesItBeforeTheTimestamp() {
        // GIVEN / WHEN
        String name = ExportFileNames.kpiFileName("xlsx", "programacion-iv", TIMESTAMP);

        // THEN
        assertEquals("export_csat_kpis_programacion-iv_" + TIMESTAMP + ".xlsx", name);
    }

    @Test
    @DisplayName("kpiFileName leaves the course out when there is no slug")
    void kpiFileName_withoutCourseSlug_leavesItOut() {
        // GIVEN / WHEN
        String empty = ExportFileNames.kpiFileName("csv", "", TIMESTAMP);
        String missing = ExportFileNames.kpiFileName("pdf", null, TIMESTAMP);

        // THEN
        assertEquals("export_csat_kpis_" + TIMESTAMP + ".csv", empty);
        assertEquals("export_csat_kpis_" + TIMESTAMP + ".pdf", missing);
    }
}
