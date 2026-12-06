package ar.edu.utn.frc.tup.p4.services.impl;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.FormulaError;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFFormulaEvaluator;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * HU108 - Arma en memoria los XLSX de los tests, como los guarda Excel: cada valor con su tipo de celda.
 *
 * <p>Una fila es una lista de valores: un {@link String} es texto, un {@link Number} es numerica, un
 * {@link Boolean} es booleana, {@link Formula} es una formula con su resultado guardado, {@link #ERROR} es una celda
 * con {@code #N/A} y {@code null} deja la celda sin crear. Una fila {@code null} queda vacia en la hoja.</p>
 */
public final class XlsxTestFiles {

    /** Una celda con el error {@code #N/A}. */
    public static final Object ERROR = new Object();

    private XlsxTestFiles() {
    }

    /**
     * Una formula; el libro se guarda con su resultado calculado, como lo deja Excel.
     *
     * @param expression la formula sin el {@code =}
     */
    public record Formula(String expression) {
    }

    /**
     * Un libro con una hoja.
     *
     * @param rows las filas, la primera es el encabezado
     * @return el XLSX
     */
    public static byte[] of(final List<?>... rows) {
        return withSheets(Arrays.asList(rows));
    }

    /**
     * Un libro con varias hojas, en orden.
     *
     * @param sheets las filas de cada hoja
     * @return el XLSX
     */
    @SafeVarargs
    public static byte[] withSheets(final List<? extends List<?>>... sheets) {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            for (final List<? extends List<?>> rows : sheets) {
                fill(workbook.createSheet(), rows);
            }
            XSSFFormulaEvaluator.evaluateAllFormulaCells(workbook);
            return bytesOf(workbook);
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        }
    }

    /**
     * Un libro con los textos escritos dentro de cada celda ({@code inlineStr}), como lo guardan otras herramientas
     * y la escritura en streaming de POI, en lugar de en la tabla de textos compartidos de Excel.
     *
     * @param rows las filas, la primera es el encabezado
     * @return el XLSX
     */
    public static byte[] withInlineText(final List<?>... rows) {
        try (SXSSFWorkbook workbook = new SXSSFWorkbook()) {
            fill(workbook.createSheet(), Arrays.asList(rows));
            final byte[] content = bytesOf(workbook);
            workbook.dispose();
            return content;
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        }
    }

    /**
     * El mismo XLSX con una entrada mas que se expande demasiado al descomprimirla: un "zip bomb".
     *
     * @param xlsx      un XLSX valido
     * @param inflated  cuantos bytes ocupa la entrada descomprimida
     * @return el XLSX con la entrada agregada
     */
    public static byte[] withBomb(final byte[] xlsx, final int inflated) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(xlsx));
             ZipOutputStream zip = new ZipOutputStream(out)) {
            for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
                zip.putNextEntry(new ZipEntry(entry.getName()));
                in.transferTo(zip);
                zip.closeEntry();
            }
            zip.putNextEntry(new ZipEntry("xl/media/bomb.bin"));
            zip.write(new byte[inflated]);
            zip.closeEntry();
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        }
        return out.toByteArray();
    }

    private static void fill(final Sheet sheet, final List<? extends List<?>> rows) {
        for (int index = 0; index < rows.size(); index++) {
            if (rows.get(index) != null) {
                fillRow(sheet.createRow(index), rows.get(index));
            }
        }
    }

    private static void fillRow(final Row row, final List<?> values) {
        for (int index = 0; index < values.size(); index++) {
            final Object value = values.get(index);
            if (value != null) {
                fillCell(row.createCell(index), value);
            }
        }
    }

    private static void fillCell(final Cell cell, final Object value) {
        if (value == ERROR) {
            cell.setCellErrorValue(FormulaError.NA.getCode());
        } else if (value instanceof Formula formula) {
            cell.setCellFormula(formula.expression());
        } else if (value instanceof Number number) {
            cell.setCellValue(number.doubleValue());
        } else if (value instanceof Boolean bool) {
            cell.setCellValue(bool);
        } else {
            cell.setCellValue(value.toString());
        }
    }

    private static byte[] bytesOf(final Workbook workbook) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        workbook.write(out);
        return out.toByteArray();
    }
}
