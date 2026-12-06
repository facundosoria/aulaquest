package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import com.lowagie.text.pdf.PdfDictionary;
import com.lowagie.text.pdf.PdfName;
import com.lowagie.text.pdf.PdfNumber;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.PdfStream;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("Unit tests for PdfStreamGeneratorImpl")
class PdfStreamGeneratorImplTest {

    private PdfStreamGeneratorImpl generator;

    @BeforeEach
    void setUp() {
        generator = new PdfStreamGeneratorImpl();
    }

    @Test
    @DisplayName("generatePdfBytes produces valid PDF byte array starting with %PDF- header")
    void generatePdfBytes_withValidHeadersAndRows_returnsPdfBytes() {
        // GIVEN
        List<String> headers = List.of("Col1", "Col2");
        List<List<String>> rows = List.of(List.of("Val1", "Val2"));

        // WHEN
        byte[] result = generator.generatePdfBytes(headers, rows);

        // THEN
        assertNotNull(result);
        assertTrue(result.length > 0);
        String headerPrefix = new String(result, 0, Math.min(result.length, 5), StandardCharsets.ISO_8859_1);
        assertTrue(headerPrefix.startsWith("%PDF"));
    }

    @Test
    @DisplayName("generatePdfBytes writes the headers and the data cells as readable text")
    void generatePdfBytes_withHeadersAndRows_containsHeaderAndCellText() throws IOException {
        // GIVEN
        List<String> headers = List.of("Alumno", "Nivel de riesgo");
        List<List<String>> rows = List.of(List.of("Ana Pérez", "Riesgo alto"));

        // WHEN
        String text = extractText(generator.generatePdfBytes(headers, rows));

        // THEN
        assertTrue(text.contains("Nivel de riesgo"), "header missing in: " + text);
        assertTrue(text.contains("Ana Pérez"), "Latin-1 data cell missing in: " + text);
        assertTrue(text.contains("Riesgo alto"), "data cell missing in: " + text);
    }

    @Test
    @DisplayName("generatePdfBytes without columns writes the empty-report notice")
    void generatePdfBytes_withoutColumns_writesNotice() throws IOException {
        // GIVEN / WHEN
        String text = extractText(generator.generatePdfBytes(List.of(), List.of()));

        // THEN
        assertTrue(text.contains("No hay registros para mostrar."), "notice missing in: " + text);
    }

    @Test
    @DisplayName("generatePdfBytes with headers and no rows writes the notice, not a header-only table")
    void generatePdfBytes_withHeadersAndNoRows_writesNotice() throws IOException {
        // GIVEN / WHEN
        byte[] pdf = generator.generatePdfBytes(List.of("Clave", "Valor"), List.of());

        // THEN
        assertTrue(new String(pdf, 0, 4, StandardCharsets.ISO_8859_1).startsWith("%PDF"));
        assertTrue(extractText(pdf).contains("No hay registros para mostrar."));
    }

    @Test
    @DisplayName("generatePdfBytes with headers and null rows writes the notice")
    void generatePdfBytes_withHeadersAndNullRows_writesNotice() throws IOException {
        // GIVEN / WHEN
        byte[] pdf = generator.generatePdfBytes(List.of("Clave", "Valor"), null);

        // THEN
        assertTrue(new String(pdf, 0, 4, StandardCharsets.ISO_8859_1).startsWith("%PDF"));
        assertTrue(extractText(pdf).contains("No hay registros para mostrar."));
    }

    private static boolean hasImageOnFirstPage(final byte[] pdf) throws IOException {
        PdfReader reader = new PdfReader(pdf);
        try {
            PdfDictionary resources = reader.getPageN(1).getAsDict(PdfName.RESOURCES);
            PdfDictionary xObjects = resources == null ? null : resources.getAsDict(PdfName.XOBJECT);
            if (xObjects == null) {
                return false;
            }
            for (PdfName key : xObjects.getKeys()) {
                PdfStream stream = xObjects.getAsStream(key);
                if (stream != null && PdfName.IMAGE.equals(stream.getAsName(PdfName.SUBTYPE))) {
                    return true;
                }
            }
            return false;
        } finally {
            reader.close();
        }
    }

    private static String extractText(final byte[] pdf) throws IOException {
        PdfReader reader = new PdfReader(pdf);
        try {
            PdfTextExtractor extractor = new PdfTextExtractor(reader);
            StringBuilder text = new StringBuilder();
            for (int page = 1; page <= reader.getNumberOfPages(); page++) {
                text.append(extractor.getTextFromPage(page)).append('\n');
            }
            return text.toString();
        } finally {
            reader.close();
        }
    }

    @Test
    @DisplayName("generatePdfBytes handles empty or null data without failure")
    void generatePdfBytes_withEmptyData_returnsValidPdf() {
        // GIVEN
        List<String> headers = List.of();
        List<List<String>> rows = List.of();

        // WHEN
        byte[] result = generator.generatePdfBytes(headers, rows);

        // THEN
        assertNotNull(result);
        assertTrue(result.length > 0);
    }

    @Test
    @DisplayName("writePdf throws IllegalArgumentException when outputStream is null")
    void writePdf_withNullStream_throwsIllegalArgumentException() {
        // GIVEN
        List<String> headers = List.of("H1");
        List<List<String>> rows = List.of(List.of("D1"));

        // WHEN & THEN
        assertThrows(IllegalArgumentException.class, () -> generator.writePdf(headers, rows, null));
    }

    @Test
    @DisplayName("writePdf successfully writes into output stream")
    void writePdf_withValidStream_writesData() throws IOException {
        // GIVEN
        List<String> headers = List.of("H1", "H2");
        List<List<String>> rows = List.of(List.of("A", "B"), List.of("C", "D"));
        ByteArrayOutputStream baos = new ByteArrayOutputStream();

        // WHEN
        generator.writePdf(headers, rows, baos);

        // THEN
        byte[] written = baos.toByteArray();
        assertTrue(written.length > 0);
    }

    /** A 1x1 PNG, as the system setting stores a logo. */
    private static final String PNG_LOGO = "data:image/png;base64,"
            + "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==";

    private static ExportReportMeta meta(final String logo) {
        return meta(null, logo);
    }

    private static ExportReportMeta meta(final String organizationName, final String logo) {
        return new ExportReportMeta("Reporte de intentos y desafíos por alumno",
                "Resumen de intentos, desafíos y nivel de riesgo de los estudiantes.",
                new ExportReportMeta.Organization(organizationName, logo),
                "20/10/2026 16:41", List.of(
                        new ExportReportMeta.Item("Fecha de generación", "20/10/2026 16:41"),
                        new ExportReportMeta.Item("Total de alumnos", "5"),
                        new ExportReportMeta.Item("Curso", "Programación IV")));
    }

    @Test
    @DisplayName("generatePdfBytes with report information writes title, description, facts and footer")
    void generatePdfBytes_withMeta_writesTitleDescriptionFactsAndFooter() throws IOException {
        // GIVEN
        List<String> headers = List.of("Alumno", "Nivel de riesgo");
        List<List<String>> rows = List.of(List.of("Ana Pérez", "Riesgo bajo"));

        // WHEN
        String text = extractText(generator.generatePdfBytes(meta(null), headers, rows));

        // THEN
        assertTrue(text.contains("Reporte de intentos y desafíos por alumno"), "title missing in: " + text);
        assertTrue(text.contains("Resumen de intentos, desafíos"), "description missing in: " + text);
        assertTrue(text.contains("Total de alumnos"), "fact label missing in: " + text);
        assertTrue(text.contains("Programación IV"), "course missing in: " + text);
        assertTrue(text.contains("Generado el 20/10/2026 16:41"), "generation date missing in: " + text);
        assertTrue(text.contains("Pág. 1 de"), "page number missing in: " + text);
        assertTrue(text.contains("Ana Pérez"), "data cell missing in: " + text);
    }

    @Test
    @DisplayName("generatePdfBytes with the name of the organization writes it in the header next to the word Reporte")
    void generatePdfBytes_withOrganizationName_writesItInTheHeader() throws IOException {
        // GIVEN
        ExportReportMeta meta = meta("Tecnológica Universitaria Provincial", null);

        // WHEN
        String text = extractText(generator.generatePdfBytes(meta, List.of("Alumno"), List.of(List.of("Ana"))));

        // THEN
        assertTrue(text.contains("Tecnológica Universitaria Provincial"), "name missing in: " + text);
        assertTrue(text.contains("Reporte"), "word missing in: " + text);
    }

    @Test
    @DisplayName("generatePdfBytes without a name writes only the word Reporte in the header")
    void generatePdfBytes_withoutOrganizationName_writesNoName() throws IOException {
        // GIVEN
        ExportReportMeta meta = meta(null, null);

        // WHEN
        String text = extractText(generator.generatePdfBytes(meta, List.of("Alumno"), List.of(List.of("Ana"))));

        // THEN
        assertFalse(text.contains("|   Reporte"), "unexpected separator in: " + text);
        assertTrue(text.contains("Reporte"), "word missing in: " + text);
    }

    @Test
    @DisplayName("generatePdfBytes with a PNG logo still writes a valid report")
    void generatePdfBytes_withPngLogo_drawsTheImageInTheHeader() throws IOException {
        // GIVEN
        List<List<String>> rows = List.of(List.of("Ana Pérez"));

        // WHEN
        byte[] result = generator.generatePdfBytes(meta(PNG_LOGO), List.of("Alumno"), rows);

        // THEN: a valid PDF whose first page really carries an image
        assertTrue(new String(result, 0, 5, StandardCharsets.ISO_8859_1).startsWith("%PDF"));
        assertTrue(hasImageOnFirstPage(result), "the PNG logo was not drawn");
    }

    @Test
    @DisplayName("generatePdfBytes with a logo OpenPDF cannot read (SVG) skips the image instead of failing")
    void generatePdfBytes_withSvgLogo_skipsTheImage() throws IOException {
        // GIVEN
        String svgLogo = "data:image/svg+xml;base64,PHN2ZyB4bWxucz0iaHR0cDovL3d3dy53My5vcmcvMjAwMC9zdmciLz4=";

        // WHEN
        String text = extractText(generator.generatePdfBytes(meta(svgLogo), List.of("Alumno"),
                List.of(List.of("Ana Pérez"))));

        // THEN
        assertTrue(text.contains("Reporte de intentos y desafíos por alumno"), "report missing in: " + text);
    }

    @Test
    @DisplayName("generatePdfBytes with a logo OpenPDF cannot read (SVG) draws no image")
    void generatePdfBytes_withSvgLogo_drawsNoImage() throws IOException {
        // GIVEN
        String svgLogo = "data:image/svg+xml;base64,PHN2ZyB4bWxucz0iaHR0cDovL3d3dy53My5vcmcvMjAwMC9zdmciLz4=";

        // WHEN
        byte[] result = generator.generatePdfBytes(meta(svgLogo), List.of("Alumno"), List.of(List.of("Ana Pérez")));

        // THEN
        assertFalse(hasImageOnFirstPage(result), "an unreadable logo must leave the header without image");
    }

    @Test
    @DisplayName("generatePdfBytes with a broken logo skips the image instead of failing")
    void generatePdfBytes_withBrokenLogo_skipsTheImage() throws IOException {
        // GIVEN
        String brokenLogo = "data:image/png;base64,AAAA";

        // WHEN
        String text = extractText(generator.generatePdfBytes(meta(brokenLogo), List.of("Alumno"),
                List.of(List.of("Ana Pérez"))));

        // THEN
        assertTrue(text.contains("Ana Pérez"), "data cell missing in: " + text);
        assertFalse(hasImageOnFirstPage(generator.generatePdfBytes(meta(brokenLogo), List.of("Alumno"),
                List.of(List.of("Ana Pérez")))), "a broken logo must leave the header without image");
    }

    @Test
    @DisplayName("generatePdfBytes with report information and many rows puts the footer on every page")
    void generatePdfBytes_withMetaAndManyRows_numbersEveryPage() throws IOException {
        // GIVEN
        List<List<String>> rows = new ArrayList<>();
        for (int i = 0; i < 120; i++) {
            rows.add(List.of("Alumno " + i));
        }

        // WHEN
        byte[] result = generator.generatePdfBytes(meta(null), List.of("Alumno"), rows);

        // THEN: every page says its own number and the real total (the text of the total comes after the "de")
        PdfReader reader = new PdfReader(result);
        try {
            int pages = reader.getNumberOfPages();
            assertTrue(pages > 1);
            PdfTextExtractor extractor = new PdfTextExtractor(reader);
            for (int page = 1; page <= pages; page++) {
                String text = extractor.getTextFromPage(page);
                assertTrue(text.matches("(?s).*Pág\\. " + page + " de\\s*" + pages + "\\b.*"),
                        "page " + page + " of " + pages + " has no 'Pág. N de M' footer in: " + text);
            }
        } finally {
            reader.close();
        }
    }

    @Test
    @DisplayName("generatePdfBytes with report information and no rows keeps the notice under the cover")
    void generatePdfBytes_withMetaAndNoRows_writesCoverAndNotice() throws IOException {
        // GIVEN / WHEN
        String text = extractText(generator.generatePdfBytes(meta(null), List.of("Alumno"), List.of()));

        // THEN
        assertTrue(text.contains("Reporte de intentos y desafíos por alumno"), "title missing in: " + text);
        assertTrue(text.contains("No hay registros para mostrar."), "notice missing in: " + text);
    }

    @Test
    @DisplayName("generatePdfBytes without report information writes no cover and no footer")
    void generatePdfBytes_withoutMeta_hasNoFooter() throws IOException {
        // GIVEN / WHEN
        String text = extractText(generator.generatePdfBytes(null, List.of("Alumno"), List.of(List.of("Ana"))));

        // THEN
        assertFalse(text.contains("Pág."), "unexpected footer in: " + text);
    }

    @Test
    @DisplayName("generatePdfBytes writes the brand word and the footer in the language of the report")
    void generatePdfBytes_withEnglishMeta_writesTheBrandAndFooterInEnglish() throws IOException {
        // GIVEN
        ExportReportMeta english = meta("UTN FRC", null).withLanguage("en");

        // WHEN
        String text = extractText(generator.generatePdfBytes(english, List.of("Alumno"), List.of(List.of("Ana"))));

        // THEN
        assertTrue(text.contains("UTN FRC   |   Report"), "brand missing in: " + text);
        assertTrue(text.contains("Generated on 20/10/2026 16:41"), "generation date missing in: " + text);
        assertTrue(text.contains("Page 1 of"), "page number missing in: " + text);
        assertFalse(text.contains("Generado el"), "Spanish footer in: " + text);
    }

    @Test
    @DisplayName("Draws uppercase diagonal organization-name watermark with low opacity across every PDF page")
    void generatePdfBytes_withOrganizationName_drawsDiagonalWatermarkOnAllPagesWithoutLogoWatermark()
            throws IOException {
        // GIVEN
        List<List<String>> rows = new ArrayList<>();
        for (int index = 0; index < 45; index++) {
            rows.add(List.of("Estudiante " + index));
        }
        ExportReportMeta orgMeta = meta("UTN Facultad Regional Córdoba", PNG_LOGO)
                .withWatermark(true);

        // WHEN
        byte[] pdf = generator.generatePdfBytes(orgMeta, List.of("Alumno"), rows);

        // THEN
        PdfReader reader = new PdfReader(pdf);
        try {
            int pages = reader.getNumberOfPages();
            assertTrue(pages >= 2, "Expected multi-page PDF to verify continuation watermark");
            PdfTextExtractor extractor = new PdfTextExtractor(reader);
            for (int page = 1; page <= pages; page++) {
                String pageText = extractor.getTextFromPage(page);
                assertTrue(pageText.contains("UTN FACULTAD REGIONAL CÓRDOBA"),
                        "Expected uppercase watermark text on page " + page + " in: " + pageText);
                assertTrue(hasOpacityExtGState(reader, page, 0.07f),
                        "Expected 0.07 fill-opacity ExtGState for diagonal watermark on page " + page);
                String rawContent = new String(reader.getPageContent(page), StandardCharsets.ISO_8859_1);
                assertTrue(rawContent.contains("0.34"),
                        "Expected rotated diagonal text matrix on page " + page);
                if (page > 1) {
                    assertFalse(hasImageOnPage(reader, page),
                            "Continuation page " + page + " must not draw an image watermark");
                }
            }
        } finally {
            reader.close();
        }
    }

    @Test
    @DisplayName("Omits diagonal watermark when watermark flag is disabled, blank or null organization")
    void generatePdfBytes_watermarkDisabledOrBlankOrg_omitsWatermarkExtGState() throws IOException {
        // GIVEN
        ExportReportMeta disabledWatermark = meta("UTN FRC", PNG_LOGO);
        ExportReportMeta blankOrgMeta = meta("   ", null).withWatermark(true);
        ExportReportMeta nullOrgMeta = meta(null, null).withWatermark(true);

        // WHEN / THEN
        for (ExportReportMeta candidate : List.of(disabledWatermark, blankOrgMeta, nullOrgMeta)) {
            byte[] pdf = generator.generatePdfBytes(candidate, List.of("Alumno"), List.of(List.of("Ana")));
            PdfReader reader = new PdfReader(pdf);
            try {
                assertEquals(1, reader.getNumberOfPages());
                assertFalse(hasOpacityExtGState(reader, 1, 0.07f));
            } finally {
                reader.close();
            }
        }
    }

    @Test
    @DisplayName("Scales down long organization names and truncates extreme lengths cleanly")
    void generatePdfBytes_veryLongOrganizationName_rendersScaledAndTruncatedWatermark() throws IOException {
        // GIVEN
        String longName = "Instituto Superior Tecnológico Metropolitano de Ciencias Aplicadas y Formación Profesional";
        ExportReportMeta orgMeta = meta(longName, null).withWatermark(true);
        ExportReportMeta extremeMeta = meta(longName + " " + longName + " " + longName, null).withWatermark(true);

        // WHEN
        byte[] pdf = generator.generatePdfBytes(orgMeta, List.of("Alumno"), List.of(List.of("Ana")));
        byte[] extremePdf = generator.generatePdfBytes(extremeMeta, List.of("Alumno"), List.of(List.of("Ana")));

        // THEN
        PdfReader reader = new PdfReader(pdf);
        try {
            String pageText = new PdfTextExtractor(reader).getTextFromPage(1);
            assertTrue(pageText.contains(longName.toUpperCase(Locale.ROOT)),
                    "Expected full uppercase organization name watermark in: " + pageText);
            assertTrue(hasOpacityExtGState(reader, 1, 0.07f));
        } finally {
            reader.close();
        }
        PdfReader extremeReader = new PdfReader(extremePdf);
        try {
            String pageText = new PdfTextExtractor(extremeReader).getTextFromPage(1);
            assertTrue(pageText.contains("..."),
                    "Expected ellipsis truncation on extreme watermark name in: " + pageText);
            assertTrue(hasOpacityExtGState(extremeReader, 1, 0.07f));
        } finally {
            extremeReader.close();
        }
    }

    @Test
    @DisplayName("Renders subtitle, secondary 2x4 KPI row, weighted columns and wraps long tokens on page 1")
    void generatePdfBytes_organizationSummaryLayout_rendersSubtitleSecondaryCardsAndWrappedTokens()
            throws IOException {
        // GIVEN
        List<String> headers = List.of(
                "Materia", "Cohorte", "Estado", "Cursado", "Modalidad",
                "Visibilidad", "Inscripción", "Inscriptos / Cupo", "IA / Calib.", "Org. Git");
        String longGitOrg = "utn-frc-tecnicatura-universitaria-en-programacion-2026";
        String unbrokenSubject = "programacionconcurrenteydistribuida2026";
        List<List<String>> rows = List.of(
                List.of("Programación IV", "2W2", "Activo", "01/08/2026 - 05/12/2026", "Híbrida",
                        "Pública", "Abierta (hasta 20/11)", "24 / 40 (60%)", "Activa · Calibrada", longGitOrg),
                List.of(unbrokenSubject, "2W3", "Borrador", "20/11/2026 - 10/04/2027", "Virtual",
                        "Por invitación", "Abre 20/11/2026", "0 / 60 (0%)", "Activa · Pendiente", "utn-so"));
        ExportReportMeta summaryMeta = meta("UTN FRC", PNG_LOGO)
                .withSubtitle("Organización: utn-frc (ACTIVE)   ·   Dominio: frc.utn.edu.ar")
                .withSecondaryInfo(List.of(
                        new ExportReportMeta.Item("Matrícula vs. cupo", "24 / 40 (60%)"),
                        new ExportReportMeta.Item("Ventana de inscripción", "1 abierta"),
                        new ExportReportMeta.Item("IA y calibración", "1/1 IA · 1 cal."),
                        new ExportReportMeta.Item("Integración Git (T05)", "GITHUB: utn-frc (Activa)")))
                .withTableFormatting(
                        List.of(19f, 9.5f, 6.5f, 10.5f, 7.5f, 7.5f, 10f, 10.5f, 9.5f, 9.5f),
                        23,
                        true)
                .withWatermark(true);

        // WHEN
        byte[] pdf = generator.generatePdfBytes(summaryMeta, headers, rows);

        // THEN
        PdfReader reader = new PdfReader(pdf);
        try {
            String pageText = new PdfTextExtractor(reader).getTextFromPage(1);
            assertTrue(pageText.contains("Dominio: frc.utn.edu.ar"), pageText);
            assertTrue(pageText.contains("Matrícula vs. cupo"), pageText);
            assertTrue(pageText.contains("Integración Git (T05)"), pageText);
            assertTrue(pageText.contains("GITHUB: utn-frc (Activa)"), pageText);
            assertTrue(pageText.contains("programacion"), pageText);
            assertTrue(pageText.contains("programacionconcurrente"), pageText);
            assertFalse(pageText.contains(unbrokenSubject), pageText);
            assertTrue(hasOpacityExtGState(reader, 1, 0.07f), pageText);
        } finally {
            reader.close();
        }
    }

    @Test
    @DisplayName("Applies localized semantic accents in English and wraps tokens without splitting surrogate pairs")
    void pdfTableCellStyler_englishSemanticAccentsAndSurrogateWrapping_handledCleanly() throws IOException {
        // GIVEN
        ExportReportMeta englishMeta = meta("UTN", null)
                .withLanguage("en")
                .withTableFormatting(List.of(50f, 50f), 20, true)
                .withWatermark(true);
        PdfTableCellStyler styler = PdfTableCellStyler.from(englishMeta, 8f);
        String tokenWithSurrogate = "ABCDEFGHIJKLMNOPQRST\uD83D\uDE80XYZ";

        // WHEN
        String wrapped = styler.formatText(tokenWithSurrogate);
        byte[] pdf = generator.generatePdfBytes(
                englishMeta,
                List.of("Status", "Window"),
                List.of(
                        List.of("Active", "Open (until 11/20)"),
                        List.of("Draft", "Opens 12/01/2026"),
                        List.of("Archived", "Closed (10/15)")));

        // THEN
        assertEquals("ABCDEFGHIJKLMNOPQRST\n\uD83D\uDE80XYZ", wrapped);
        assertFalse(styler.fontFor("Active").getColor().equals(styler.fontFor("Draft").getColor()));
        assertFalse(styler.fontFor("Open (until 11/20)").getColor()
                .equals(styler.fontFor("Closed (10/15)").getColor()));
        PdfReader reader = new PdfReader(pdf);
        try {
            String rawContent = new String(reader.getPageContent(1), StandardCharsets.ISO_8859_1);
            assertTrue(rawContent.contains("0.015") || rawContent.contains("0.47"),
                    "Expected semantic green tint in PDF stream");
            assertTrue(rawContent.contains("0.70") || rawContent.contains("0.32"),
                    "Expected semantic amber tint in PDF stream");
        } finally {
            reader.close();
        }
    }

    private static boolean hasImageOnPage(final PdfReader reader, final int page) {
        PdfDictionary resources = reader.getPageN(page).getAsDict(PdfName.RESOURCES);
        if (resources == null) {
            return false;
        }
        PdfDictionary xObjects = resources.getAsDict(PdfName.XOBJECT);
        if (xObjects == null) {
            return false;
        }
        for (PdfName key : xObjects.getKeys()) {
            PdfStream stream = xObjects.getAsStream(key);
            if (stream != null && PdfName.IMAGE.equals(stream.getAsName(PdfName.SUBTYPE))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasOpacityExtGState(final PdfReader reader, final int page, final float expectedOpacity) {
        PdfDictionary resources = reader.getPageN(page).getAsDict(PdfName.RESOURCES);
        if (resources == null) {
            return false;
        }
        PdfDictionary extGState = resources.getAsDict(PdfName.EXTGSTATE);
        if (extGState == null) {
            return false;
        }
        for (PdfName key : extGState.getKeys()) {
            PdfDictionary state = extGState.getAsDict(key);
            if (state != null) {
                PdfNumber ca = state.getAsNumber(new PdfName("ca"));
                if (ca != null && Math.abs(ca.floatValue() - expectedOpacity) < 0.01f) {
                    return true;
                }
            }
        }
        return false;
    }
}
