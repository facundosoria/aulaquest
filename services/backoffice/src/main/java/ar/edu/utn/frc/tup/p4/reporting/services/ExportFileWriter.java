package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportTable;
import ar.edu.utn.frc.tup.p4.reporting.entities.ExportFormat;

/**
 * Writes an export table in one file format. Adding a format means adding a
 * bean of this type: the exports pick it up through {@link ExportFileWriters}.
 */
public interface ExportFileWriter {

    /**
     * Format this writer produces.
     *
     * @return the export format
     */
    ExportFormat format();

    /**
     * Content-Type of the produced file.
     *
     * @return the media type sent with the download
     */
    String contentType();

    /**
     * Extension of the produced file, without the dot.
     *
     * @return the file extension
     */
    String extension();

    /**
     * Writes the table as a complete file.
     *
     * @param table headers, rows and numeric columns
     * @return the file bytes
     */
    byte[] write(ExportTable table);
}
