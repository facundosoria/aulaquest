package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.CsvFileWriter;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.CsvStreamGeneratorImpl;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.ExcelFileWriter;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.ExcelStreamGeneratorImpl;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.PdfFileWriter;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.PdfStreamGeneratorImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("Unit tests for ExportFileWriters")
class ExportFileWritersTest {

    private ExportFileWriters writers;

    @BeforeEach
    void setUp() {
        writers = new ExportFileWriters(List.of(
                new CsvFileWriter(new CsvStreamGeneratorImpl()),
                new PdfFileWriter(new PdfStreamGeneratorImpl()),
                new ExcelFileWriter(new ExcelStreamGeneratorImpl())));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ExportFormat.class)
    @DisplayName("Every export format has a writer that produces it")
    void writerFor_everyFormat_returnsItsWriter(ExportFormat format) {
        // GIVEN / WHEN
        ExportFileWriter writer = writers.writerFor(format);

        // THEN
        assertEquals(format, writer.format());
    }

    @Test
    @DisplayName("supported lists every format in the order of the enum")
    void supported_withEveryWriter_listsTheFormatsInEnumOrder() {
        // GIVEN / WHEN
        List<ExportFormat> supported = writers.supported();

        // THEN
        assertEquals(List.of(ExportFormat.values()), supported);
    }

    @ParameterizedTest(name = "\"{0}\" is {1}")
    @CsvSource({"CSV,CSV", "pdf,PDF", "'  xlsx  ',XLSX", "Pdf,PDF"})
    @DisplayName("parse reads a format name ignoring case and surrounding blanks")
    void parse_knownName_returnsTheFormat(String text, ExportFormat expected) {
        // GIVEN / WHEN
        Optional<ExportFormat> parsed = writers.parse(text);

        // THEN
        assertEquals(Optional.of(expected), parsed);
    }

    @ParameterizedTest(name = "\"{0}\"")
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "DOC", "csv;pdf", "X LSX"})
    @DisplayName("parse returns empty for a blank or unknown name")
    void parse_blankOrUnknownName_returnsEmpty(String text) {
        // GIVEN / WHEN
        Optional<ExportFormat> parsed = writers.parse(text);

        // THEN
        assertTrue(parsed.isEmpty());
    }

    @Test
    @DisplayName("parse returns empty for a format that exists but has no writer")
    void parse_formatWithoutWriter_returnsEmpty() {
        // GIVEN
        ExportFileWriters csvOnly = new ExportFileWriters(List.of(new CsvFileWriter(new CsvStreamGeneratorImpl())));

        // WHEN
        Optional<ExportFormat> parsed = csvOnly.parse("PDF");

        // THEN
        assertTrue(parsed.isEmpty());
        assertEquals(List.of(ExportFormat.CSV), csvOnly.supported());
    }

    @Test
    @DisplayName("writerFor refuses a format without writer and a null format")
    void writerFor_formatWithoutWriterOrNull_throwsIllegalArgument() {
        // GIVEN
        ExportFileWriters csvOnly = new ExportFileWriters(List.of(new CsvFileWriter(new CsvStreamGeneratorImpl())));

        // WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> csvOnly.writerFor(ExportFormat.XLSX));
        assertThrows(IllegalArgumentException.class, () -> csvOnly.writerFor(null));
    }

    @Test
    @DisplayName("The startup check passes when every format has a writer")
    void requireEveryFormat_everyWriter_passes() {
        // GIVEN / WHEN / THEN
        assertDoesNotThrow(() -> writers.requireEveryFormat());
    }

    @Test
    @DisplayName("The startup check names the formats left without a writer")
    void requireEveryFormat_formatsWithoutWriter_throwsIllegalState() {
        // GIVEN
        ExportFileWriters csvOnly = new ExportFileWriters(List.of(new CsvFileWriter(new CsvStreamGeneratorImpl())));

        // WHEN
        IllegalStateException error = assertThrows(IllegalStateException.class, csvOnly::requireEveryFormat);

        // THEN
        assertTrue(error.getMessage().contains("PDF"));
        assertTrue(error.getMessage().contains("XLSX"));
    }

    @Test
    @DisplayName("Two writers for the same format stop the registry from being built")
    void constructor_twoWritersForTheSameFormat_throwsIllegalState() {
        // GIVEN
        List<ExportFileWriter> duplicated = List.of(
                new CsvFileWriter(new CsvStreamGeneratorImpl()),
                new CsvFileWriter(new CsvStreamGeneratorImpl()));

        // WHEN / THEN
        assertThrows(IllegalStateException.class, () -> new ExportFileWriters(duplicated));
    }

    @Test
    @DisplayName("A registry without writers supports nothing")
    void constructor_withoutWriters_supportsNothing() {
        // GIVEN / WHEN
        ExportFileWriters empty = new ExportFileWriters(List.of());

        // THEN
        assertTrue(empty.supported().isEmpty());
        assertTrue(empty.parse("CSV").isEmpty());
    }

    @Test
    @DisplayName("ExportTable.of has no numeric column and missing parts become empty")
    void exportTable_ofAndNulls_areNeverNull() {
        // GIVEN / WHEN
        ExportTable table = ExportTable.of(List.of("A"), List.of(List.of("1")));
        ExportTable empty = new ExportTable(null, null, null);

        // THEN
        assertTrue(table.numericColumns().isEmpty());
        assertTrue(empty.headers().isEmpty());
        assertTrue(empty.rows().isEmpty());
        assertTrue(empty.numericColumns().isEmpty());
    }
}
