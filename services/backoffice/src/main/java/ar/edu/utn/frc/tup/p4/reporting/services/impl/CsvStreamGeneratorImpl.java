package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.services.CsvStreamGenerator;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Implementation of {@link CsvStreamGenerator} complying with RFC 4180
 * and OWASP CSV / Formula Injection (CWE-1236) mitigations.
 */
@Service
@NoArgsConstructor
public final class CsvStreamGeneratorImpl implements CsvStreamGenerator {

    /** Standard CRLF line terminator for RFC 4180 CSV files. */
    private static final String CRLF = "\r\n";

    /** CSV separator character. */
    private static final char COMMA = ',';

    /** CSV quote character. */
    private static final char QUOTE = '"';

    /** Double quotes replacement for escaped quotes. */
    private static final String ESCAPED_QUOTE = "\"\"";

    /** Single quote prefix to neutralize formula execution in spreadsheets. */
    private static final String FORMULA_PREFIX = "'";

    /** Tab, which opens a formula as the first character of a cell. */
    private static final char TAB = '\t';

    /** Carriage return, which also opens a formula as a first character. */
    private static final char CARRIAGE_RETURN = '\r';

    /** Characters that open a formula, with their full-width forms. */
    private static final String FORMULA_TRIGGERS = "=+-@＝＋－＠";

    /** A plain number: data, not a formula, even when it is negative. */
    private static final Pattern PLAIN_NUMBER = Pattern.compile("-?\\d+([.,]\\d+)?");

    /** UTF-8 byte order mark, so spreadsheets read the file as UTF-8. */
    private static final byte[] BYTE_ORDER_MARK = "﻿".getBytes(StandardCharsets.UTF_8);

    /**
     * {@inheritDoc}
     */
    @Override
    public void writeCsv(final List<String> headers,
                         final List<List<String>> rows,
                         final OutputStream outputStream) throws IOException {
        if (outputStream == null) {
            throw new IllegalArgumentException("OutputStream must not be null");
        }

        final BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(outputStream, StandardCharsets.UTF_8));

        if (headers != null && !headers.isEmpty()) {
            writeRow(writer, headers);
        }

        if (rows != null) {
            for (List<String> row : rows) {
                if (row != null) {
                    writeRow(writer, row);
                }
            }
        }

        writer.flush();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public byte[] generateCsvBytes(final List<String> headers, final List<List<String>> rows) {
        final ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try {
            writeCsv(headers, rows, baos);
        } catch (IOException e) {
            throw new UncheckedIOException("Error generating CSV bytes in memory", e);
        }
        final byte[] csv = baos.toByteArray();
        return csv.length == 0 ? csv : withByteOrderMark(csv);
    }

    private byte[] withByteOrderMark(final byte[] csv) {
        final ByteArrayOutputStream marked = new ByteArrayOutputStream(BYTE_ORDER_MARK.length + csv.length);
        marked.writeBytes(BYTE_ORDER_MARK);
        marked.writeBytes(csv);
        return marked.toByteArray();
    }

    private void writeRow(final BufferedWriter writer, final List<String> fields) throws IOException {
        final StringBuilder builder = new StringBuilder();
        for (int i = 0; i < fields.size(); i++) {
            if (i > 0) {
                builder.append(COMMA);
            }
            builder.append(escapeField(fields.get(i)));
        }
        builder.append(CRLF);
        writer.write(builder.toString());
    }

    private String escapeField(final String value) {
        if (value == null) {
            return "";
        }
        String sanitized = value;
        if (isFormulaTrigger(sanitized)) {
            sanitized = FORMULA_PREFIX + sanitized;
        }

        final boolean containsQuote = sanitized.indexOf(QUOTE) >= 0;
        final boolean containsComma = sanitized.indexOf(COMMA) >= 0;
        final boolean containsNewline = sanitized.indexOf('\n') >= 0 || sanitized.indexOf('\r') >= 0;

        if (containsQuote || containsComma || containsNewline) {
            final String escaped = containsQuote ? sanitized.replace("\"", ESCAPED_QUOTE) : sanitized;
            return "\"" + escaped + "\"";
        }
        return sanitized;
    }

    // A spreadsheet skips the blanks before the content, so the trigger
    // is the first character that is not a blank. A tab or a carriage
    // return in the first place opens a formula too. A plain number
    // such as -5 is data, not a formula.
    private boolean isFormulaTrigger(final String value) {
        if (value.isEmpty()) {
            return false;
        }
        final char first = value.charAt(0);
        if (first == TAB || first == CARRIAGE_RETURN) {
            return true;
        }
        int start = 0;
        while (start < value.length() && isBlank(value.charAt(start))) {
            start++;
        }
        return start < value.length()
                && FORMULA_TRIGGERS.indexOf(value.charAt(start)) >= 0
                && !PLAIN_NUMBER.matcher(value.substring(start).strip()).matches();
    }

    private boolean isBlank(final char character) {
        return Character.isWhitespace(character) || Character.isSpaceChar(character);
    }
}
