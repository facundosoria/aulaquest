package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportReportMeta;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;

/**
 * Generates Portable Document Format (PDF) files from tabular datasets.
 */
public interface PdfStreamGenerator {

    /**
     * Writes headers and tabular rows into the given output stream as a PDF document.
     *
     * @param headers column headers
     * @param rows row cells
     * @param outputStream target output stream
     * @throws IOException when writing to the stream fails
     */
    void writePdf(List<String> headers, List<List<String>> rows, OutputStream outputStream) throws IOException;

    /**
     * Generates a complete PDF document in memory and returns its bytes.
     *
     * @param headers column headers
     * @param rows row cells
     * @return PDF binary content
     */
    byte[] generatePdfBytes(List<String> headers, List<List<String>> rows);

    /**
     * Writes a report as a PDF with its cover and footer, or a bare table.
     * @param meta what the report says about itself, or null for none
     * @param headers column headers
     * @param rows row cells
     * @param outputStream target output stream
     * @throws IOException when writing to the stream fails
     */
    void writePdf(ExportReportMeta meta, List<String> headers, List<List<String>> rows,
                  OutputStream outputStream) throws IOException;

    /**
     * Generates a complete PDF report in memory and returns its bytes.
     * @param meta what the report says about itself, or null for none
     * @param headers column headers
     * @param rows row cells
     * @return PDF binary content
     */
    byte[] generatePdfBytes(ExportReportMeta meta, List<String> headers, List<List<String>> rows);
}
