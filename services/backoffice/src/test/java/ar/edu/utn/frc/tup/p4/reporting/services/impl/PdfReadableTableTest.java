package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.PdfTableLayout;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.PdfTableLayout.CellTone;
import com.lowagie.text.Element;
import com.lowagie.text.Paragraph;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Tests the readable layout of a PDF table, alone and through the generator. */
@Tag("unit")
@DisplayName("Readable PDF table")
class PdfReadableTableTest {

    /** Texts of a Spanish report. */
    private static final ReportTexts SPANISH = ReportTexts.of("es");

    @Test
    @DisplayName("A run of identical rows is drawn once with its count; other rows keep their order")
    void joinRepeats_identicalRun_drawsOnceWithCount() {
        // GIVEN
        List<List<String>> rows = new ArrayList<>(List.of(List.of("a", "Docente asignado"),
                List.of("a", "Docente asignado"), List.of("a", "Docente asignado"), List.of("b", "Otro")));
        rows.add(null);

        // WHEN
        List<List<String>> joined = PdfReadableTable.joinRepeats(rows, 2, 1);
        List<List<String>> untouched = PdfReadableTable.joinRepeats(rows, 2, PdfTableLayout.NO_REPEAT_COUNT);

        // THEN
        assertThat(joined).containsExactly(List.of("a", "Docente asignado (×3)"), List.of("b", "Otro"));
        assertThat(untouched).hasSize(4);
    }

    @Test
    @DisplayName("Hidden columns and, when asked, empty columns are left out")
    void visibleColumns_hiddenAndEmpty_areLeftOut() {
        // GIVEN
        List<List<String>> rows = List.of(List.of("x", "", "y", "z"), List.of("x", " ", "y"));
        PdfTableLayout layout = PdfTableLayout.readableLayout().withHiddenColumns(Set.of(0)).withoutEmptyColumns();

        // WHEN
        List<Integer> visible = PdfReadableTable.visibleColumns(4, rows, layout);
        List<Integer> plain = PdfReadableTable.visibleColumns(4, rows, PdfTableLayout.readableLayout());

        // THEN
        assertThat(visible).containsExactly(2, 3);
        assertThat(plain).containsExactly(0, 1, 2, 3);
    }

    @Test
    @DisplayName("No row, or no column left to draw, gives the sentence of an empty report")
    void build_nothingToDraw_givesEmptySentence() {
        // GIVEN
        PdfTableLayout hidesAll = PdfTableLayout.readableLayout().withHiddenColumns(Set.of(0));

        // WHEN
        Element noRows = PdfReadableTable.build(List.of("A"), List.of(), PdfTableLayout.readableLayout(), SPANISH);
        Element noColumns = PdfReadableTable.build(List.of("A"), List.of(List.of("x")), hidesAll, SPANISH);
        Element headless = PdfReadableTable.build(List.of(), List.of(List.of("x", "y")),
                PdfTableLayout.readableLayout(), SPANISH);

        // THEN
        assertThat(noRows).isInstanceOf(Paragraph.class);
        assertThat(((Paragraph) noRows).getContent()).isEqualTo("No hay registros para mostrar.");
        assertThat(noColumns).isInstanceOf(Paragraph.class);
        assertThat(headless).isInstanceOf(PdfPTable.class);
        assertThat(((PdfPTable) headless).getNumberOfColumns()).isEqualTo(2);
    }

    @Test
    @DisplayName("The weights of the layout size the visible columns; numbers are narrower by default")
    void build_weights_sizeVisibleColumns() {
        // GIVEN
        PdfTableLayout weighted = PdfTableLayout.readableLayout()
                .withColumnWeights(List.of(3f, 1f, 2f)).withHiddenColumns(Set.of(1));
        PdfTableLayout numeric = PdfTableLayout.readableLayout().withNumericColumns(Set.of(1));
        List<List<String>> rows = List.of(List.of("a", "1", "b"));

        // WHEN
        PdfPTable byWeight = (PdfPTable) PdfReadableTable.build(List.of("A", "B", "C"), rows, weighted, SPANISH);
        PdfPTable byKind = (PdfPTable) PdfReadableTable.build(List.of("A", "B", "C"), rows, numeric, SPANISH);

        // THEN
        byWeight.setTotalWidth(100f);
        byKind.setTotalWidth(100f);
        assertThat(byWeight.getNumberOfColumns()).isEqualTo(2);
        assertThat(relative(byWeight.getAbsoluteWidths())).containsExactly(0.6f, 0.4f);
        assertThat(relative(byKind.getAbsoluteWidths())).containsExactly(0.4f, 0.2f, 0.4f);
    }

    @Test
    @DisplayName("Wide tables of every density draw all their cells, tones and short rows included")
    void build_everyDensity_drawsAllCells() {
        // GIVEN
        Map<String, CellTone> tones = Map.of("ok", CellTone.POSITIVE, "warn", CellTone.WARNING,
                "bad", CellTone.DANGER, "none", CellTone.MUTED);
        PdfTableLayout layout = PdfTableLayout.readableLayout().withTones(tones);

        // WHEN / THEN
        for (int columns : new int[] {3, 9, 14}) {
            List<String> headers = new ArrayList<>();
            for (int i = 0; i < columns; i++) {
                headers.add("H" + i);
            }
            List<List<String>> rows = new ArrayList<>(List.of(List.of("ok", "warn", "bad"),
                    List.of("none"), headers));
            rows.add(Arrays.asList("x", null, "y"));
            PdfPTable table = (PdfPTable) PdfReadableTable.build(headers, rows, layout, SPANISH);
            assertThat(table.getNumberOfColumns()).isEqualTo(columns);
            assertThat(table.getRows()).hasSize(rows.size() + 1);
        }
    }

    @Test
    @DisplayName("A report with the readable layout reaches the PDF without hidden columns and with joined rows")
    void generator_readableLayout_writesTheTable() throws IOException {
        // GIVEN
        PdfTableLayout layout = PdfTableLayout.readableLayout()
                .withHiddenColumns(Set.of(1))
                .withNumericColumns(Set.of(2))
                .withRepeatCountColumn(0)
                .withoutEmptyColumns();
        ExportReportMeta meta = new ExportReportMeta("Auditoría administrativa", "Cambios", null, "17/11/2026",
                List.of(new ExportReportMeta.Item("Registros", "3"))).withTableLayout(layout);
        List<List<String>> rows = List.of(List.of("Docente asignado", "Curso oculto", "12", ""),
                List.of("Docente asignado", "Curso oculto", "12", ""), List.of("Otro", "Curso oculto", "4", ""));

        // WHEN
        byte[] pdf = new PdfStreamGeneratorImpl().generatePdfBytes(meta,
                List.of("Evento", "Curso", "Intentos", "Motivo"), rows);

        // THEN
        String text = textOf(pdf);
        assertThat(text).contains("Docente asignado (×2)", "Intentos", "Otro");
        assertThat(text).doesNotContain("Curso oculto", "Motivo");
    }

    @Test
    @DisplayName("A readable report with no rows says so instead of drawing an empty table")
    void generator_readableLayoutWithoutRows_saysThereAreNone() throws IOException {
        // GIVEN
        ExportReportMeta meta = new ExportReportMeta("Reporte", "", null, "17/11/2026", List.of())
                .withTableLayout(PdfTableLayout.readableLayout());

        // WHEN
        byte[] pdf = new PdfStreamGeneratorImpl().generatePdfBytes(meta, null, null);

        // THEN
        assertThat(textOf(pdf)).contains("No hay registros para mostrar.");
    }

    @Test
    @DisplayName("A missing layout keeps the classic grid")
    void meta_nullLayout_keepsClassicGrid() {
        // GIVEN
        ExportReportMeta meta = new ExportReportMeta("Reporte", "", null, "", List.of());

        // WHEN
        ExportReportMeta reset = meta.withTableLayout(PdfTableLayout.readableLayout()).withTableLayout(null);

        // THEN
        assertThat(meta.tableLayout()).isEqualTo(PdfTableLayout.CLASSIC);
        assertThat(reset.tableLayout()).isEqualTo(PdfTableLayout.CLASSIC);
        assertThat(PdfTableLayout.readableLayout().withColumnWeights(null).withTones(null).columnWeights()).isEmpty();
    }

    private static float[] relative(final float[] widths) {
        float total = 0f;
        for (float width : widths) {
            total += width;
        }
        float[] shares = new float[widths.length];
        for (int i = 0; i < widths.length; i++) {
            shares[i] = Math.round(widths[i] / total * 10f) / 10f;
        }
        return shares;
    }

    private static String textOf(final byte[] pdf) throws IOException {
        try (PdfReader reader = new PdfReader(pdf)) {
            PdfTextExtractor extractor = new PdfTextExtractor(reader);
            StringBuilder text = new StringBuilder();
            for (int page = 1; page <= reader.getNumberOfPages(); page++) {
                text.append(extractor.getTextFromPage(page)).append('\n');
            }
            return text.toString();
        }
    }
}
