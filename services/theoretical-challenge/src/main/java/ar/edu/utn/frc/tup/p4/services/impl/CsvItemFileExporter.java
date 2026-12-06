package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportQuestion;
import ar.edu.utn.frc.tup.p4.services.ItemFileExporter;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.csv.QuoteMode;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** HU114 CA2 - CSV UTF-8 con las mismas columnas que lee la importacion (las de la plantilla). */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class CsvItemFileExporter implements ItemFileExporter {
    /** Nombre canonico del formato en la descarga y en los errores. */
    private static final String FORMAT_NAME = "csv";

    /** @return extension CSV */
    @Override
    public String format() {
        return FORMAT_NAME;
    }

    /** @return MIME y codificacion del lector */
    @Override
    public String contentType() {
        return "text/csv;charset=UTF-8";
    }

    /**
     * Usa comillas en todas las celdas para conservar saltos y espacios interiores con Commons CSV.
     * @param questions preguntas autorizadas
     * @return archivo reimportable, o rechazo de la descarga entera
     */
    @Override
    public byte[] export(final List<ItemExportQuestion> questions) {
        final StringWriter output = new StringWriter();
        final CSVFormat csv = CSVFormat.DEFAULT.builder().setHeader(TabularItemExportMapper.HEADER.toArray(String[]::new))
                .setQuoteMode(QuoteMode.ALL).get();
        try (CSVPrinter printer = new CSVPrinter(output, csv)) {
            for (final ItemExportQuestion question : questions) {
                final Map<String, String> cells = TabularItemExportMapper.cellsOf(question, format());
                printer.printRecord(TabularItemExportMapper.HEADER.stream().map(column -> cells.getOrDefault(column, "")).toList());
            }
        } catch (IOException failed) {
            throw new UncheckedIOException("No se pudo generar el CSV", failed);
        }
        return output.toString().getBytes(StandardCharsets.UTF_8);
    }

}
