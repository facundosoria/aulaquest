package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("Unit tests for ExcelStreamGeneratorImpl")
class ExcelStreamGeneratorImplTest {

    private ExcelStreamGeneratorImpl generator;

    @BeforeEach
    void setUp() {
        generator = new ExcelStreamGeneratorImpl();
    }

    @Test
    @DisplayName("generateExcelBytes produces readable XLSX workbook with headers and data")
    void generateExcelBytes_withValidData_producesReadableWorkbook() throws IOException {
        // GIVEN
        List<String> headers = List.of("ColA", "ColB");
        List<List<String>> rows = List.of(List.of("ValueA1", "ValueB1"));

        // WHEN
        byte[] bytes = generator.generateExcelBytes(headers, rows);

        // THEN
        assertNotNull(bytes);
        assertTrue(bytes.length > 0);

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            XSSFSheet sheet = workbook.getSheetAt(0);
            assertNotNull(sheet);
            XSSFRow headerRow = sheet.getRow(0);
            assertEquals("ColA", headerRow.getCell(0).getStringCellValue());
            assertEquals("ColB", headerRow.getCell(1).getStringCellValue());

            XSSFRow dataRow = sheet.getRow(1);
            assertEquals("ValueA1", dataRow.getCell(0).getStringCellValue());
            assertEquals("ValueB1", dataRow.getCell(1).getStringCellValue());
        }
    }

    @Test
    @DisplayName("generateExcelBytes preserves string values without formula evaluation")
    void generateExcelBytes_withFormulaTrigger_storesAsStringCell() throws IOException {
        // GIVEN
        List<String> headers = List.of("FormulaCol");
        List<List<String>> rows = List.of(
                List.of("=1+1"),
                List.of("@SUM(A1:A5)"),
                List.of("+100"),
                List.of("-42")
        );

        // WHEN
        byte[] bytes = generator.generateExcelBytes(headers, rows);

        // THEN
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            XSSFSheet sheet = workbook.getSheetAt(0);
            assertEquals("=1+1", sheet.getRow(1).getCell(0).getStringCellValue());
            assertEquals("@SUM(A1:A5)", sheet.getRow(2).getCell(0).getStringCellValue());
            assertEquals("+100", sheet.getRow(3).getCell(0).getStringCellValue());
            assertEquals("-42", sheet.getRow(4).getCell(0).getStringCellValue());
        }
    }

    @Test
    @DisplayName("generateExcelBytes keeps a formula-looking text as a plain string cell, unchanged")
    void generateExcelBytes_withFormulaLookingText_keepsItAsPlainText() throws IOException {
        // GIVEN
        List<String> texts = List.of("=1+1", "@SUM(A1)", "+cmd", "-2+3");

        // WHEN
        byte[] bytes = generator.generateExcelBytes(List.of("Col"), texts.stream().map(List::of).toList());

        // THEN
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            for (int i = 0; i < texts.size(); i++) {
                Cell cell = workbook.getSheetAt(0).getRow(i + 1).getCell(0);
                assertEquals(CellType.STRING, cell.getCellType());
                assertEquals(texts.get(i), cell.getStringCellValue());
            }
        }
    }

    @Test
    @DisplayName("generateExcelBytes cuts a cell longer than the Excel limit instead of failing")
    void generateExcelBytes_withOversizedCell_truncatesIt() throws IOException {
        // GIVEN
        String huge = "x".repeat(40_000);

        // WHEN
        byte[] bytes = generator.generateExcelBytes(List.of("Col"), List.of(List.of(huge)));

        // THEN
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            String cell = workbook.getSheetAt(0).getRow(1).getCell(0).getStringCellValue();
            assertEquals(32_767, cell.length());
            assertTrue(cell.endsWith("..."));
        }
    }

    @Test
    @DisplayName("writeExcel throws IllegalArgumentException when outputStream is null")
    void writeExcel_withNullStream_throwsIllegalArgumentException() {
        // GIVEN
        List<String> headers = List.of("H1");
        List<List<String>> rows = List.of(List.of("D1"));

        // WHEN & THEN
        assertThrows(IllegalArgumentException.class, () -> generator.writeExcel(headers, rows, null));
    }

    @Test
    @DisplayName("writeExcel handles empty headers and rows gracefully")
    void writeExcel_withEmptyData_writesEmptySheet() throws IOException {
        // GIVEN
        ByteArrayOutputStream baos = new ByteArrayOutputStream();

        // WHEN
        generator.writeExcel(List.of(), List.of(), baos);

        // THEN
        byte[] bytes = baos.toByteArray();
        assertTrue(bytes.length > 0);
    }

    @Test
    @DisplayName("generateExcelBytes stores the plain numbers of a numeric column as numeric cells")
    void generateExcelBytes_numericColumn_storesPlainNumbersAsNumbers() throws IOException {
        // GIVEN
        List<String> headers = List.of("Name", "Pct", "Count");
        List<List<String>> rows = List.of(List.of("A", "82.6", "0"), List.of("B", "-1.5", "42"));

        // WHEN
        byte[] bytes = generator.generateExcelBytes(headers, rows, Set.of(1, 2));

        // THEN
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            XSSFSheet sheet = workbook.getSheetAt(0);
            assertEquals(CellType.STRING, sheet.getRow(1).getCell(0).getCellType());
            assertEquals(CellType.NUMERIC, sheet.getRow(1).getCell(1).getCellType());
            assertEquals(82.6, sheet.getRow(1).getCell(1).getNumericCellValue());
            assertEquals(0.0, sheet.getRow(1).getCell(2).getNumericCellValue());
            assertEquals(-1.5, sheet.getRow(2).getCell(1).getNumericCellValue());
            assertEquals(42.0, sheet.getRow(2).getCell(2).getNumericCellValue());
        }
    }

    @Test
    @DisplayName("generateExcelBytes keeps text, formulas, leading zeros and long numbers of a numeric column as text")
    void generateExcelBytes_numericColumnWithNonNumbers_keepsThemAsText() throws IOException {
        // GIVEN
        List<String> values = List.of("=1+1", "-2+3", "+5", "007", "1,5", "12345678901234567");
        List<List<String>> rows = values.stream().map(List::of).toList();

        // WHEN
        byte[] bytes = generator.generateExcelBytes(List.of("Col"), rows, Set.of(0));

        // THEN
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            for (int i = 0; i < values.size(); i++) {
                Cell cell = workbook.getSheetAt(0).getRow(i + 1).getCell(0);
                assertEquals(CellType.STRING, cell.getCellType(), "row " + i);
                assertEquals(values.get(i), cell.getStringCellValue());
            }
        }
    }

    @Test
    @DisplayName("generateExcelBytes writes an empty value of a numeric column as a blank cell")
    void generateExcelBytes_emptyValueInNumericColumn_writesBlankCell() throws IOException {
        // GIVEN
        List<String> withNull = new ArrayList<>(List.of("B"));
        withNull.add(null);
        List<List<String>> rows = List.of(List.of("A", ""), withNull, List.of("C"));

        // WHEN
        byte[] bytes = generator.generateExcelBytes(List.of("Text", "Number"), rows, Set.of(1));

        // THEN
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            XSSFSheet sheet = workbook.getSheetAt(0);
            for (int i = 1; i <= rows.size(); i++) {
                assertEquals(CellType.BLANK, sheet.getRow(i).getCell(1).getCellType(), "row " + i);
            }
            assertEquals(CellType.STRING, sheet.getRow(1).getCell(0).getCellType());
        }
    }

    @Test
    @DisplayName("generateExcelBytes keeps a number outside the numeric columns as text")
    void generateExcelBytes_numberOutsideNumericColumns_staysText() throws IOException {
        // GIVEN
        List<List<String>> rows = List.of(List.of("42", "42"));

        // WHEN
        byte[] bytes = generator.generateExcelBytes(List.of("Text", "Number"), rows, Set.of(1));

        // THEN
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            XSSFRow row = workbook.getSheetAt(0).getRow(1);
            assertEquals(CellType.STRING, row.getCell(0).getCellType());
            assertEquals(CellType.NUMERIC, row.getCell(1).getCellType());
        }
    }

    @Test
    @DisplayName("generateExcelBytes without numeric columns writes every cell as text, as before")
    void generateExcelBytes_withoutNumericColumns_writesEveryCellAsText() throws IOException {
        // GIVEN
        List<List<String>> rows = List.of(List.of("42", "82.6"));

        // WHEN
        byte[] withEmptySet = generator.generateExcelBytes(List.of("A", "B"), rows, Set.of());
        byte[] withNullSet = generator.generateExcelBytes(List.of("A", "B"), rows, null);

        // THEN
        for (byte[] bytes : List.of(withEmptySet, withNullSet)) {
            try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
                XSSFRow row = workbook.getSheetAt(0).getRow(1);
                assertEquals(CellType.STRING, row.getCell(0).getCellType());
                assertEquals(CellType.STRING, row.getCell(1).getCellType());
            }
        }
    }

    @Test
    @DisplayName("generateExcelBytes with null rows produces workbook with headers only")
    void generateExcelBytes_withNullRows_producesWorkbookWithOnlyHeaders() throws IOException {
        // GIVEN
        List<String> headers = List.of("Col1", "Col2");

        // WHEN
        byte[] bytes = generator.generateExcelBytes(headers, null);

        // THEN
        assertNotNull(bytes);
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            XSSFSheet sheet = workbook.getSheetAt(0);
            assertNotNull(sheet);
            assertEquals(1, sheet.getPhysicalNumberOfRows());
            assertEquals("Col1", sheet.getRow(0).getCell(0).getStringCellValue());
        }
    }

    @Test
    @DisplayName("generateExcelBytes with null header cell writes empty text and handles rows safely")
    void generateExcelBytes_withNullHeaderCell_writesEmptyText() throws IOException {
        // GIVEN
        List<String> headers = new ArrayList<>();
        headers.add(null);
        headers.add("ValidHeader");

        // WHEN
        byte[] bytes = generator.generateExcelBytes(headers, List.of(List.of("val1", "val2")));

        // THEN
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            XSSFSheet sheet = workbook.getSheetAt(0);
            assertNotNull(sheet);
            XSSFRow headerRow = sheet.getRow(0);
            assertNotNull(headerRow.getCell(0));
            assertEquals(CellType.STRING, headerRow.getCell(0).getCellType());
            assertEquals("", headerRow.getCell(0).getStringCellValue());
            assertNotNull(headerRow.getCell(1));
            assertEquals("ValidHeader", headerRow.getCell(1).getStringCellValue());

            XSSFRow dataRow = sheet.getRow(1);
            assertEquals("val1", dataRow.getCell(0).getStringCellValue());
            assertEquals("val2", dataRow.getCell(1).getStringCellValue());
        }
    }

    @Test
    @DisplayName("generateExcelBytes without headers infers column count from first row")
    void generateExcelBytes_withoutHeaders_infersColumnCountFromFirstRow() throws IOException {
        // GIVEN
        List<List<String>> rows = List.of(
                List.of("val1", "val2", "val3"),
                List.of("val4", "val5", "val6")
        );

        // WHEN
        byte[] bytes = generator.generateExcelBytes(null, rows);

        // THEN
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            XSSFSheet sheet = workbook.getSheetAt(0);
            assertEquals(2, sheet.getPhysicalNumberOfRows());
            XSSFRow firstRow = sheet.getRow(0);
            assertEquals("val1", firstRow.getCell(0).getStringCellValue());
            assertEquals("val2", firstRow.getCell(1).getStringCellValue());
            assertEquals("val3", firstRow.getCell(2).getStringCellValue());
        }
    }
}
