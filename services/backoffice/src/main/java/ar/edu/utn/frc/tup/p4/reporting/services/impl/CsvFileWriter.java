package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.services.CsvStreamGenerator;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileWriter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Writes exports as RFC 4180 CSV. Every cell is text, so the numeric
 * columns of the table do not change anything here.
 */
@Component
@RequiredArgsConstructor
public class CsvFileWriter implements ExportFileWriter {

    /** CSV Content-Type with UTF-8 character encoding. */
    private static final String CONTENT_TYPE = "text/csv; charset=UTF-8";

    /** Generator that sanitizes and encodes the CSV. */
    private final CsvStreamGenerator csvStreamGenerator;

    /**
     * {@inheritDoc}
     */
    @Override
    public ExportFormat format() {
        return ExportFormat.CSV;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String contentType() {
        return CONTENT_TYPE;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String extension() {
        return "csv";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public byte[] write(final ExportTable table) {
        return csvStreamGenerator.generateCsvBytes(table.headers(), table.rows());
    }
}
