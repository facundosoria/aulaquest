package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.entities.ExportType;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests of the texts around the table of an exported report: language
 * choice, and that every language has every text.
 */
@Tag("unit")
@DisplayName("ReportTexts")
class ReportTextsTest {

    private static final List<String> KEYS = List.of(
            "label.generated_at", "label.total_students", "label.students_at_risk", "label.course",
            "label.records", "course.fallback", "course.whole_platform", "course.whole_organization",
            "brand.word", "footer.generated", "footer.page", "footer.of", "note.risk");

    @Test
    @DisplayName("normalize keeps a supported language in lower case and gives Spanish for anything else")
    void normalize_anyInput_returnsASupportedLanguage() {
        // GIVEN / WHEN / THEN
        assertEquals("en", ReportTexts.normalize("en"));
        assertEquals("pt", ReportTexts.normalize(" PT "));
        assertEquals("es", ReportTexts.normalize("es"));
        assertEquals("es", ReportTexts.normalize(null));
        assertEquals("es", ReportTexts.normalize("fr"));
        assertEquals("es", ReportTexts.normalize(""));
        // A region is ignored: never Spanish for an English or a Portuguese reader
        assertEquals("en", ReportTexts.normalize("en-US"));
        assertEquals("pt", ReportTexts.normalize("pt_BR"));
        assertEquals("es", ReportTexts.normalize("es-AR"));
        assertEquals("es", ReportTexts.normalize("fr-FR"));
    }

    @Test
    @DisplayName("Every language has every text, none of them blank")
    void get_everyLanguageAndKey_hasAText() {
        // GIVEN / WHEN / THEN
        for (String language : ReportTexts.SUPPORTED) {
            ReportTexts texts = ReportTexts.of(language);
            for (String key : KEYS) {
                assertFalse(texts.get(key).isBlank(), language + " " + key);
            }
            for (ExportType type : ExportType.values()) {
                assertFalse(texts.get("title", type.name()).isBlank(), language + " title " + type);
                assertFalse(texts.get("description", type.name()).isBlank(), language + " description " + type);
                assertFalse(texts.get("sheet", type.name()).isBlank(), language + " sheet " + type);
            }
        }
    }

    @Test
    @DisplayName("Each language writes its own words")
    void of_eachLanguage_writesItsOwnWords() {
        // GIVEN / WHEN / THEN
        assertEquals("Reporte", ReportTexts.of("es").get("brand.word"));
        assertEquals("Report", ReportTexts.of("en").get("brand.word"));
        assertEquals("Relatório", ReportTexts.of("pt").get("brand.word"));
        assertEquals("Reporte", ReportTexts.of("fr").get("brand.word"));
        assertNotEquals(ReportTexts.of("es").get("note.risk"), ReportTexts.of("en").get("note.risk"));
    }

    @Test
    @DisplayName("A sheet name fits the 31 characters Excel allows, in every language")
    void get_sheetNames_fitExcel() {
        // GIVEN / WHEN / THEN
        for (String language : ReportTexts.SUPPORTED) {
            for (ExportType type : ExportType.values()) {
                String name = ReportTexts.of(language).get("sheet", type.name());
                assertEquals(true, name.length() <= 31, language + " " + name);
            }
        }
    }

    @Test
    @DisplayName("has tells the keys a bundle knows, and format fills the placeholders of a text")
    void hasAndFormat_readKeysAndFillPlaceholders() {
        // GIVEN
        ReportTexts spanish = ReportTexts.of("es");
        ReportTexts english = ReportTexts.of("en");

        // WHEN / THEN
        assertTrue(spanish.has("audit.event.PROFESSOR_ASSIGNED"));
        assertFalse(spanish.has("audit.event.UNKNOWN"));
        assertFalse(spanish.has(null));
        assertEquals("Alumno 7", spanish.format("student.fallback", "7"));
        assertEquals("09/11/2026 al 17/11/2026", spanish.format("audit.period.range", "09/11/2026", "17/11/2026"));
        assertEquals("Student 7", english.format("student.fallback", "7"));
    }

    @Test
    @DisplayName("Every language words the student and audit columns, with no key left behind")
    void everyLanguage_hasTheNewColumns() {
        for (String language : ReportTexts.SUPPORTED) {
            ReportTexts texts = ReportTexts.of(language);
            assertEquals(10, StudentRows.headers(texts, false).size());
            assertEquals(8, ParameterAuditRows.headersIn(texts).size());
            assertTrue(texts.has("risk.RED") && texts.has("locale.tag") && texts.has("title.CSAT_KPI"));
        }
        assertEquals("High risk", StudentRows.riskLabel(RiskLevel.RED,
                ReportTexts.of("en")));
    }
}
