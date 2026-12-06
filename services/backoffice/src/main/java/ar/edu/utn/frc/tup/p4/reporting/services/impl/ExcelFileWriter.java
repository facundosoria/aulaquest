package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.services.ExcelStreamGenerator;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileWriter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Writes exports as an XLSX workbook. The numeric columns of the table are
 * stored as numbers, so they can be added up or charted.
 */
@Component
@RequiredArgsConstructor
public class ExcelFileWriter implements ExportFileWriter {

    /** XLSX Content-Type. */
    private static final String CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    /** Generator that streams the workbook. */
    private final ExcelStreamGenerator excelStreamGenerator;

    /**
     * {@inheritDoc}
     */
    @Override
    public ExportFormat format() {
        return ExportFormat.XLSX;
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
        return "xlsx";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public byte[] write(final ExportTable table) {
        if (table.meta() != null) {
            return excelStreamGenerator.generateExcelBytes(table);
        }
        // Without numeric columns, the all-text path the reports used before.
        if (table.numericColumns().isEmpty()) {
            return excelStreamGenerator.generateExcelBytes(table.headers(), table.rows());
        }
        return excelStreamGenerator.generateExcelBytes(table.headers(), table.rows(), table.numericColumns());
    }
}
