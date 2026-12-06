package ar.edu.utn.frc.tup.p4.reporting.services;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;

/**
 * Service for generating streaming CSV reports adhering to RFC 4180.
 */
public interface CsvStreamGenerator {

    /**
     * Writes headers and data rows to the provided output stream in UTF-8 format.
     *
     * @param headers column header titles
     * @param rows rows containing string values
     * @param outputStream target output stream to write to
     * @throws IOException if an I/O error occurs while writing
     */
    void writeCsv(List<String> headers, List<List<String>> rows, OutputStream outputStream) throws IOException;

    /**
     * Generates in-memory UTF-8 CSV bytes, after a byte order mark that makes
     * spreadsheets read the file as UTF-8. An empty CSV stays empty.
     *
     * @param headers column header titles
     * @param rows rows containing string values
     * @return byte array containing the generated CSV
     */
    byte[] generateCsvBytes(List<String> headers, List<List<String>> rows);
}
