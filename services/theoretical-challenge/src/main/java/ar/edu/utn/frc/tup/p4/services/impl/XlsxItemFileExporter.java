package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportQuestion;
import ar.edu.utn.frc.tup.p4.services.ItemFileExporter;
import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** HU114 - Excel reimportable con las catorce columnas y los cinco tipos de la plantilla de HU108. */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class XlsxItemFileExporter implements ItemFileExporter {
    /** Columnas que Excel debe guardar como numeros para evitar ambiguedades regionales. */
    private static final Set<String> NUMBER_COLUMNS = Set.of(ItemRowMapper.CORRECT_OPTION,
            ItemRowMapper.NUMERIC_ANSWER, ItemRowMapper.TOLERANCE);

    /** @return extension XLSX */
    @Override
    public String format() {
        return XlsxItemFileReader.EXTENSION;
    }

    /** @return tipo de contenido de Excel */
    @Override
    public String contentType() {
        return ItemImportTemplateServiceImpl.XLSX_TYPE;
    }

    /**
     * Genera un libro completo; los textos se escriben como texto, incluso si empiezan con igual.
     * @param questions preguntas autorizadas
     * @return libro XLSX reimportable, o rechazo de la descarga entera
     */
    @Override
    public byte[] export(final List<ItemExportQuestion> questions) {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            final Sheet sheet = workbook.createSheet(ItemImportTemplateServiceImpl.SHEET_NAME);
            writeHeader(workbook, sheet);
            for (final ItemExportQuestion question : questions) {
                final Map<String, String> values = TabularItemExportMapper.cellsOf(question, format());
                final Row row = sheet.createRow(sheet.getLastRowNum() + 1);
                writeRow(row, values, question);
            }
            sheet.createFreezePane(0, 1);
            final ByteArrayOutputStream output = new ByteArrayOutputStream();
            workbook.write(output);
            return output.toByteArray();
        } catch (IOException failed) {
            throw new UncheckedIOException("No se pudo generar el Excel", failed);
        }
    }

    /**
     * Las reglas de {@link #export} para una pregunta, sin armar un libro: crear uno por pregunta hacia lenta la
     * verificacion de 200.
     * @param question pregunta autorizada
     */
    @Override
    public void requireWritable(final ItemExportQuestion question) {
        TabularItemExportMapper.cellsOf(question, format()).forEach((name, value) -> {
            if (value.isEmpty() || ItemRowMapper.CORRECT_VALUE.equals(name) || OpenAnswerColumns.AI_CORRECTION.equals(name)) {
                return;
            }
            if (NUMBER_COLUMNS.contains(name)) {
                exactNumber(value, question);
            } else if (value.length() > SpreadsheetVersion.EXCEL2007.getMaxTextLength()) {
                throw ItemExportCompatibility.rejected(question, format(), "Excel no admite un texto tan largo en una celda");
            }
        });
    }

    private static void writeHeader(final XSSFWorkbook workbook, final Sheet sheet) {
        final Font bold = workbook.createFont();
        bold.setBold(true);
        final CellStyle style = workbook.createCellStyle();
        style.setFont(bold);
        final Row header = sheet.createRow(0);
        for (int column = 0; column < TabularItemExportMapper.HEADER.size(); column++) {
            final Cell cell = header.createCell(column);
            cell.setCellValue(TabularItemExportMapper.HEADER.get(column));
            cell.setCellStyle(style);
        }
    }

    private void writeRow(final Row row, final Map<String, String> values, final ItemExportQuestion question) {
        for (int column = 0; column < TabularItemExportMapper.HEADER.size(); column++) {
            final String name = TabularItemExportMapper.HEADER.get(column);
            final String value = values.getOrDefault(name, "");
            if (!value.isEmpty()) {
                final Cell cell = row.createCell(column);
                if (NUMBER_COLUMNS.contains(name)) {
                    cell.setCellValue(exactNumber(value, question));
                } else if (ItemRowMapper.CORRECT_VALUE.equals(name) || OpenAnswerColumns.AI_CORRECTION.equals(name)) {
                    cell.setCellValue(Boolean.parseBoolean(value));
                } else if (value.length() > SpreadsheetVersion.EXCEL2007.getMaxTextLength()) {
                    // HU90 (H-16): POI rechaza la celda con IllegalArgumentException, que terminaria en 500.
                    throw ItemExportCompatibility.rejected(question, format(), "Excel no admite un texto tan largo en una celda");
                } else {
                    cell.setCellValue(value);
                }
            }
        }
    }

    private double exactNumber(final String value, final ItemExportQuestion question) {
        final BigDecimal original = new BigDecimal(value);
        final double number = original.doubleValue();
        if (!Double.isFinite(number) || BigDecimal.valueOf(number).compareTo(original) != 0) {
            throw ItemExportCompatibility.rejected(question, format(), "Excel no conserva la precision de este numero");
        }
        return number;
    }
}
