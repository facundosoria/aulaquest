package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;
import ar.edu.utn.frc.tup.p4.reporting.services.ExportFileWriter;
import ar.edu.utn.frc.tup.p4.reporting.services.PdfStreamGenerator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Writes exports as a PDF report: the table and, when the table carries
 * it, the information of the report around it. Every cell is text, so
 * the numeric columns of the table do not change anything here.
 */
@Component
@RequiredArgsConstructor
public class PdfFileWriter implements ExportFileWriter {

    /** PDF Content-Type. */
    private static final String CONTENT_TYPE = "application/pdf";

    /** Generator that lays out the PDF table. */
    private final PdfStreamGenerator pdfStreamGenerator;

    /**
     * {@inheritDoc}
     */
    @Override
    public ExportFormat format() {
        return ExportFormat.PDF;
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
        return "pdf";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public byte[] write(final ExportTable table) {
        return pdfStreamGenerator.generatePdfBytes(table.meta(), table.headers(), table.rows());
    }
}
