package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests of the spreadsheet of a report: the cover above the table (brand
 * line, logo, title, description, facts), the table, and the note below it.
 */
@Tag("unit")
@DisplayName("Excel report sheet")
class ExcelReportSheetTest {

    /** A 1x1 PNG, as the system setting stores a logo. */
    private static final String PNG_LOGO = "data:image/png;base64,"
            + "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==";

    private static final List<String> HEADERS = List.of("Alumno", "Curso", "Intentos", "Nivel de riesgo");

    private static final List<List<String>> ROWS = List.of(
            List.of("Alumno 1", "Programación IV", "5", "Riesgo bajo"),
            List.of("Alumno 2", "Programación IV", "6", "Riesgo alto"));

    private ExcelStreamGeneratorImpl generator;

    @BeforeEach
    void setUp() {
        generator = new ExcelStreamGeneratorImpl();
    }

    private static ExportReportMeta meta(final String name, final String logo, final String note) {
        return new ExportReportMeta("Reporte de intentos y desafíos por alumno",
                "Resumen de intentos, desafíos y nivel de riesgo de los estudiantes del curso.",
                new ExportReportMeta.Organization(name, logo), "04/11/2026 23:08", List.of(
                        new ExportReportMeta.Item("Fecha de generación", "04/11/2026 23:08"),
                        new ExportReportMeta.Item("Total de alumnos", "2"),
                        new ExportReportMeta.Item("Curso", "Programación IV")))
                .withSheet("Resumen del curso", note);
    }

    private XSSFWorkbook workbookOf(final ExportReportMeta meta) throws IOException {
        byte[] bytes = generator.generateExcelBytes(new ExportTable(HEADERS, ROWS, Set.of(2), meta));
        return new XSSFWorkbook(new ByteArrayInputStream(bytes));
    }

    private static String text(final XSSFSheet sheet, final int row, final int col) {
        Row r = sheet.getRow(row);
        return r == null || r.getCell(col) == null ? null : r.getCell(col).getStringCellValue();
    }

    @Test
    @DisplayName("It names the sheet after the report and puts the organization and the word Reporte in the brand line")
    void generateExcelBytes_withMeta_namesTheSheetAndWritesTheBrandLine() throws IOException {
        // GIVEN / WHEN
        try (XSSFWorkbook workbook = workbookOf(meta("UTN FRC - TUP", null, null))) {
            // THEN
            assertEquals("Resumen del curso", workbook.getSheetName(0));
            assertEquals("UTN FRC - TUP   |   Reporte", text(workbook.getSheetAt(0), 0, 1));
        }
    }

    @Test
    @DisplayName("The brand line says only Reporte when the organization has no name")
    void generateExcelBytes_organizationWithoutName_writesOnlyReporte() throws IOException {
        // GIVEN / WHEN
        try (XSSFWorkbook workbook = workbookOf(meta(null, null, null))) {
            // THEN
            assertEquals("Reporte", text(workbook.getSheetAt(0), 0, 1));
        }
    }

    @Test
    @DisplayName("It writes the title, the description and one card per fact above the table")
    void generateExcelBytes_withMeta_writesTitleDescriptionAndCards() throws IOException {
        // GIVEN / WHEN
        try (XSSFWorkbook workbook = workbookOf(meta("TUP", null, null))) {
            XSSFSheet sheet = workbook.getSheetAt(0);

            // THEN
            assertEquals("Reporte de intentos y desafíos por alumno", text(sheet, 3, 0));
            assertTrue(text(sheet, 4, 0).startsWith("Resumen de intentos"));
            assertEquals("Fecha de generación", text(sheet, 6, 0));
            assertEquals("04/11/2026 23:08", text(sheet, 7, 0));
            assertEquals("Total de alumnos", text(sheet, 6, 1));
            assertEquals("2", text(sheet, 7, 1));
            assertEquals("Curso", text(sheet, 6, 2));
            assertEquals("Programación IV", text(sheet, 7, 2));
        }
    }

    @Test
    @DisplayName("The table follows the cover, with its header and the numeric column stored as numbers")
    void generateExcelBytes_withMeta_writesTheTableBelowTheCover() throws IOException {
        // GIVEN / WHEN
        try (XSSFWorkbook workbook = workbookOf(meta("TUP", null, null))) {
            XSSFSheet sheet = workbook.getSheetAt(0);

            // THEN: cover rows 0-7, spacer 8, header 9, data from 10
            assertEquals("Alumno", text(sheet, 9, 0));
            assertEquals("Nivel de riesgo", text(sheet, 9, 3));
            assertEquals("Alumno 1", text(sheet, 10, 0));
            assertEquals(5d, sheet.getRow(10).getCell(2).getNumericCellValue());
            assertEquals("Riesgo alto", text(sheet, 11, 3));
        }
    }

    @Test
    @DisplayName("It writes the note two rows under the table, and nothing when there is none")
    void generateExcelBytes_withNote_writesItBelowTheTable() throws IOException {
        // GIVEN
        String note = "Nivel de riesgo: indicador de seguimiento.";

        // WHEN
        try (XSSFWorkbook withNote = workbookOf(meta("TUP", null, note));
             XSSFWorkbook withoutNote = workbookOf(meta("TUP", null, null))) {
            // THEN
            assertTrue(text(withNote.getSheetAt(0), 13, 0).endsWith(note));
            assertEquals(null, text(withoutNote.getSheetAt(0), 13, 0));
        }
    }

    @Test
    @DisplayName("It draws the logo when it is a PNG data URL and leaves it out when it is not readable")
    void generateExcelBytes_logo_isDrawnOnlyWhenReadable() throws IOException {
        // GIVEN / WHEN
        try (XSSFWorkbook withLogo = workbookOf(meta("TUP", PNG_LOGO, null));
             XSSFWorkbook broken = workbookOf(meta("TUP", "data:image/png;base64,AAAA", null));
             XSSFWorkbook svg = workbookOf(meta("TUP", "data:image/svg+xml;base64,PHN2Zy8+", null))) {
            // THEN
            assertEquals(1, withLogo.getAllPictures().size());
            assertEquals(0, broken.getAllPictures().size());
            assertEquals(0, svg.getAllPictures().size());
        }
    }

    @Test
    @DisplayName("It filters the table, sets the page to print and freezes nothing, so the cover scrolls")
    void generateExcelBytes_withMeta_filtersSetsThePageAndFreezesNothing() throws IOException {
        // GIVEN / WHEN
        try (XSSFWorkbook workbook = workbookOf(meta("TUP", null, null))) {
            XSSFSheet sheet = workbook.getSheetAt(0);

            // THEN
            assertNull(sheet.getPaneInformation());
            assertEquals("A10:D12", sheet.getCTWorksheet().getAutoFilter().getRef());
            assertTrue(sheet.getPrintSetup().getLandscape());
            assertEquals("Pág. &P de &N", sheet.getFooter().getRight());
        }
    }

    @Test
    @DisplayName("A report without rows still has its cover and header")
    void generateExcelBytes_withoutRows_keepsCoverAndHeader() throws IOException {
        // GIVEN
        byte[] bytes = generator.generateExcelBytes(
                new ExportTable(HEADERS, List.of(), Set.of(), meta("TUP", null, null)));

        // WHEN
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            // THEN
            assertEquals("Alumno", text(workbook.getSheetAt(0), 9, 0));
        }
    }

    @Test
    @DisplayName("Without report information it is the plain table as before")
    void generateExcelBytes_withoutMeta_writesThePlainTable() throws IOException {
        // GIVEN / WHEN
        byte[] bytes = generator.generateExcelBytes(new ExportTable(HEADERS, ROWS, Set.of(2), null));

        // THEN
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertEquals("Report", workbook.getSheetName(0));
            assertEquals("Alumno", text(workbook.getSheetAt(0), 0, 0));
        }
    }

    @Test
    @DisplayName("It writes the brand line and the page footer in the language of the report")
    void generateExcelBytes_withPortugueseMeta_writesTheBrandAndFooterInPortuguese() throws IOException {
        // GIVEN
        ExportReportMeta portuguese = meta("UTN FRC", null, null).withLanguage("pt");

        // WHEN
        try (XSSFWorkbook workbook = workbookOf(portuguese)) {
            // THEN
            assertEquals("UTN FRC   |   Relatório", text(workbook.getSheetAt(0), 0, 1));
            assertEquals("Pág. &P de &N", workbook.getSheetAt(0).getFooter().getRight());
        }
    }

    @Test
    @DisplayName("It writes optional subtitle and secondary KPI row before the table when configured")
    void generateExcelBytes_withSubtitleAndSecondaryCards_writesThemBeforeTable() throws IOException {
        // GIVEN
        ExportReportMeta enriched = meta("UTN FRC", null, null)
                .withSubtitle("Organización: utn-frc (ACTIVE) · Zona horaria: America/Argentina/Buenos_Aires")
                .withSecondaryInfo(List.of(
                        new ExportReportMeta.Item("Matrícula vs. cupo", "0 / 50 (0%)"),
                        new ExportReportMeta.Item("Integración Git (T05)", "No configurada")));

        // WHEN
        try (XSSFWorkbook workbook = workbookOf(enriched)) {
            XSSFSheet sheet = workbook.getSheetAt(0);
            // THEN
            assertEquals("Organización: utn-frc (ACTIVE) · Zona horaria: America/Argentina/Buenos_Aires",
                    text(sheet, 5, 0));
            assertEquals("Fecha de generación", text(sheet, 7, 0));
            assertEquals("Matrícula vs. cupo", text(sheet, 9, 0));
            assertEquals("0 / 50 (0%)", text(sheet, 10, 0));
            assertEquals("Alumno", text(sheet, 12, 0));
        }
    }
}
