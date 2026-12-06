package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.services.CsvStreamGenerator;
import ar.edu.utn.frc.tup.p4.reporting.services.ExcelStreamGenerator;
import ar.edu.utn.frc.tup.p4.reporting.services.PdfStreamGenerator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for the CSV, PDF and XLSX export file writers")
class ExportFileWriterImplsTest {

    private static final List<String> HEADERS = List.of("Curso", "Respuestas");
    private static final List<List<String>> ROWS = List.of(List.of("Curso 1", "12"));
    private static final byte[] BYTES = {1, 2, 3};

    @Mock
    private CsvStreamGenerator csvStreamGenerator;

    @Mock
    private PdfStreamGenerator pdfStreamGenerator;

    @Mock
    private ExcelStreamGenerator excelStreamGenerator;

    @Nested
    @DisplayName("CsvFileWriter")
    class Csv {

        @Test
        @DisplayName("declares CSV, its UTF-8 Content-Type and the csv extension")
        void metadata_csvWriter_declaresCsvTypeAndExtension() {
            // GIVEN
            CsvFileWriter writer = new CsvFileWriter(csvStreamGenerator);

            // WHEN / THEN
            assertEquals(ExportFormat.CSV, writer.format());
            assertEquals("text/csv; charset=UTF-8", writer.contentType());
            assertEquals("csv", writer.extension());
        }

        @Test
        @DisplayName("write delegates to the CSV generator with the headers and rows")
        void write_table_delegatesToTheCsvGenerator() {
            // GIVEN
            CsvFileWriter writer = new CsvFileWriter(csvStreamGenerator);
            when(csvStreamGenerator.generateCsvBytes(HEADERS, ROWS)).thenReturn(BYTES);

            // WHEN
            byte[] bytes = writer.write(new ExportTable(HEADERS, ROWS, Set.of(1)));

            // THEN
            assertArrayEquals(BYTES, bytes);
        }
    }

    @Nested
    @DisplayName("PdfFileWriter")
    class Pdf {

        @Test
        @DisplayName("declares PDF, its Content-Type and the pdf extension")
        void metadata_pdfWriter_declaresPdfTypeAndExtension() {
            // GIVEN
            PdfFileWriter writer = new PdfFileWriter(pdfStreamGenerator);

            // WHEN / THEN
            assertEquals(ExportFormat.PDF, writer.format());
            assertEquals("application/pdf", writer.contentType());
            assertEquals("pdf", writer.extension());
        }

        @Test
        @DisplayName("write delegates to the PDF generator with the headers and rows")
        void write_table_delegatesToThePdfGenerator() {
            // GIVEN
            PdfFileWriter writer = new PdfFileWriter(pdfStreamGenerator);
            when(pdfStreamGenerator.generatePdfBytes(null, HEADERS, ROWS)).thenReturn(BYTES);

            // WHEN
            byte[] bytes = writer.write(new ExportTable(HEADERS, ROWS, Set.of(1)));

            // THEN
            assertArrayEquals(BYTES, bytes);
        }
    }

    @Nested
    @DisplayName("ExcelFileWriter")
    class Excel {

        @Test
        @DisplayName("declares XLSX, its Content-Type and the xlsx extension")
        void metadata_excelWriter_declaresXlsxTypeAndExtension() {
            // GIVEN
            ExcelFileWriter writer = new ExcelFileWriter(excelStreamGenerator);

            // WHEN / THEN
            assertEquals(ExportFormat.XLSX, writer.format());
            assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", writer.contentType());
            assertEquals("xlsx", writer.extension());
        }

        @Test
        @DisplayName("write passes the numeric columns to the Excel generator")
        void write_tableWithNumericColumns_passesThemToTheGenerator() {
            // GIVEN
            ExcelFileWriter writer = new ExcelFileWriter(excelStreamGenerator);
            when(excelStreamGenerator.generateExcelBytes(HEADERS, ROWS, Set.of(1))).thenReturn(BYTES);

            // WHEN
            byte[] bytes = writer.write(new ExportTable(HEADERS, ROWS, Set.of(1)));

            // THEN
            assertArrayEquals(BYTES, bytes);
            verify(excelStreamGenerator, never()).generateExcelBytes(anyList(), anyList());
        }

        @Test
        @DisplayName("write with report information gives the generator the cover to draw")
        void write_tableWithMeta_usesTheReportGenerator() {
            // GIVEN
            ExcelFileWriter writer = new ExcelFileWriter(excelStreamGenerator);
            ExportReportMeta meta = new ExportReportMeta("Reporte", "Descripción", null, "20/10/2026 16:41",
                    List.of());
            ExportTable table = new ExportTable(HEADERS, ROWS, Set.of(1), meta);
            when(excelStreamGenerator.generateExcelBytes(table)).thenReturn(BYTES);

            // WHEN
            byte[] bytes = writer.write(table);

            // THEN
            assertArrayEquals(BYTES, bytes);
            verify(excelStreamGenerator, never()).generateExcelBytes(anyList(), anyList(), anySet());
        }

        @Test
        @DisplayName("write without numeric columns takes the all-text path the reports used before")
        void write_tableWithoutNumericColumns_usesTheAllTextGenerator() {
            // GIVEN
            ExcelFileWriter writer = new ExcelFileWriter(excelStreamGenerator);
            when(excelStreamGenerator.generateExcelBytes(HEADERS, ROWS)).thenReturn(BYTES);

            // WHEN
            byte[] bytes = writer.write(ExportTable.of(HEADERS, ROWS));

            // THEN
            assertArrayEquals(BYTES, bytes);
            verify(excelStreamGenerator, never()).generateExcelBytes(anyList(), anyList(), anySet());
        }
    }
}
