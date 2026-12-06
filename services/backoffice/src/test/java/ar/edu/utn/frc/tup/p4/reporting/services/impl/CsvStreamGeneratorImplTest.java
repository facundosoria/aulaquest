package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Tag("unit")
@DisplayName("Unit tests for CsvStreamGeneratorImpl")
class CsvStreamGeneratorImplTest {

    private final CsvStreamGeneratorImpl generator = new CsvStreamGeneratorImpl();

    private static String write(List<String> headers, List<List<String>> rows) throws Exception {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        new CsvStreamGeneratorImpl().writeCsv(headers, rows, outputStream);
        return outputStream.toString(StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("writeCsv with a null output stream is rejected")
    void writeCsv_nullOutputStream_throwsIllegalArgumentException() {
        // GIVEN / WHEN
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> generator.writeCsv(List.of("h"), List.of(), null));

        // THEN
        assertEquals("OutputStream must not be null", error.getMessage());
    }

    @Test
    @DisplayName("writeCsv with null headers and rows writes nothing")
    void writeCsv_nullHeadersAndRows_writesNothing() throws Exception {
        // GIVEN / WHEN
        String csv = write(null, null);

        // THEN
        assertEquals("", csv);
    }

    @Test
    @DisplayName("writeCsv with empty headers skips the header row and writes the rows")
    void writeCsv_emptyHeaders_writesOnlyRows() throws Exception {
        // GIVEN / WHEN
        String csv = write(List.of(), List.of(List.of("a", "b")));

        // THEN
        assertEquals("a,b\r\n", csv);
    }

    @Test
    @DisplayName("writeCsv with null rows writes only the header row")
    void writeCsv_nullRows_writesOnlyHeaders() throws Exception {
        // GIVEN / WHEN
        String csv = write(List.of("h1"), null);

        // THEN
        assertEquals("h1\r\n", csv);
    }

    @Test
    @DisplayName("writeCsv skips a null row inside the row list")
    void writeCsv_nullRowInsideRows_skipsIt() throws Exception {
        // GIVEN / WHEN
        String csv = write(List.of("h1"), Arrays.asList(List.of("v1"), null));

        // THEN
        assertEquals("h1\r\nv1\r\n", csv);
    }

    @Test
    @DisplayName("writeCsv renders a null field as an empty field")
    void writeCsv_nullField_writesEmptyField() throws Exception {
        // GIVEN / WHEN
        String csv = write(List.of("h1", "h2"), List.of(Arrays.asList("v1", null)));

        // THEN
        assertEquals("h1,h2\r\nv1,\r\n", csv);
    }

    @Test
    @DisplayName("writeCsv quotes fields with comma, quotes or newlines and escapes quotes")
    void writeCsv_specialCharacters_quotesAndEscapes() throws Exception {
        // GIVEN / WHEN
        String csv = write(List.of("c", "q", "n", "r", ""),
                List.of(List.of("a,b", "a\"b", "a\nb", "a\rb", "")));

        // THEN
        assertEquals("c,q,n,r,\r\n\"a,b\",\"a\"\"b\",\"a\nb\",\"a\rb\",\r\n", csv);
    }

    @Test
    @DisplayName("escapeField neutralizes every formula trigger with a leading quote")
    void writeCsv_formulaTriggers_prefixedWithQuote() throws Exception {
        // GIVEN / WHEN
        String csv = write(List.of("=SUM(A1)", "+cmd", "-1+1", "@x", "\tname", "\rrow"), List.of());

        // THEN
        assertEquals("'=SUM(A1),'+cmd,'-1+1,'@x,'\tname,\"'\rrow\"\r\n", csv);
    }

    @Test
    @DisplayName("generateCsvBytes builds the CSV bytes in memory, after a UTF-8 byte order mark for spreadsheets")
    void generateCsvBytes_validContent_returnsBytesWithByteOrderMark() {
        // GIVEN
        byte[] byteOrderMark = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

        // WHEN
        byte[] bytes = generator.generateCsvBytes(List.of("h"), List.of(List.of("v")));

        // THEN
        assertArrayEquals(byteOrderMark, Arrays.copyOfRange(bytes, 0, byteOrderMark.length));
        assertEquals("h\r\nv\r\n",
                new String(bytes, byteOrderMark.length, bytes.length - byteOrderMark.length, StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("writeCsv writes plain RFC 4180 text, with no byte order mark")
    void writeCsv_content_hasNoByteOrderMark() throws Exception {
        // GIVEN / WHEN
        String csv = write(List.of("h"), List.of(List.of("v")));

        // THEN
        assertEquals("h\r\nv\r\n", csv);
    }

    @Test
    @DisplayName("writeCsv keeps plain numbers numeric, so a negative one is not turned into text")
    void writeCsv_plainNumbers_areNotPrefixed() throws Exception {
        // GIVEN / WHEN
        String csv = write(List.of("h"), List.of(List.of("-5", "-5.5", "-5,5", "12", "+5", "-", "-5e3")));

        // THEN: only the plain numbers are left alone; a lone sign, an exponent and a plus are still prefixed
        assertEquals("h\r\n-5,-5.5,\"-5,5\",12,'+5,'-,'-5e3\r\n", csv);
    }

    @Test
    @DisplayName("writeCsv neutralizes a formula trigger that comes after leading whitespace")
    void writeCsv_triggerAfterLeadingWhitespace_isPrefixed() throws Exception {
        // GIVEN / WHEN
        String csv = write(List.of("h"), List.of(List.of(" =1+1", "  @x", "\n=1+1", " -5", "text =1+1")));

        // THEN: " -5" is a plain number and "text =1+1" does not start with a trigger
        assertEquals("h\r\n' =1+1,'  @x,\"'\n=1+1\", -5,text =1+1\r\n", csv);
    }

    @Test
    @DisplayName("writeCsv leaves a value made only of blanks as it is, with no prefix")
    void writeCsv_blankOnlyValue_isNotPrefixed() throws Exception {
        // GIVEN / WHEN: spaces, and no-break spaces, which are not Java whitespace
        String csv = write(List.of("h"), List.of(List.of("   ", "  ")));

        // THEN: there is no trigger to neutralize
        assertEquals("h\r\n   ,  \r\n", csv);
    }

    @Test
    @DisplayName("writeCsv neutralizes a formula trigger that comes after a no-break space")
    void writeCsv_triggerAfterNoBreakSpace_isPrefixed() throws Exception {
        // GIVEN / WHEN: a no-break space is skipped by a spreadsheet but is not Java whitespace
        String csv = write(List.of("h"), List.of(List.of(" =1+1", "  @x")));

        // THEN
        assertEquals("h\r\n' =1+1,'  @x\r\n", csv);
    }

    @Test
    @DisplayName("writeCsv neutralizes the full-width variants of the formula triggers")
    void writeCsv_fullWidthTriggers_arePrefixed() throws Exception {
        // GIVEN: full-width equals, plus, minus and at sign
        String csv = write(List.of("h"), List.of(List.of("＝1+1", "＋cmd", "－1", "＠x")));

        // WHEN / THEN
        assertEquals("h\r\n'＝1+1,'＋cmd,'－1,'＠x\r\n", csv);
    }

    @Test
    @DisplayName("writeCsv with empty headers and null rows writes nothing at all")
    void writeCsv_emptyHeadersAndNullRows_writesNothing() throws Exception {
        // GIVEN / WHEN
        String csv = write(List.of(), null);

        // THEN
        assertEquals("", csv);
    }

    @Test
    @DisplayName("generateCsvBytes with null headers and rows returns empty bytes")
    void generateCsvBytes_nullHeadersAndRows_returnsEmptyBytes() {
        // GIVEN / WHEN
        byte[] bytes = generator.generateCsvBytes(null, null);

        // THEN
        assertEquals(0, bytes.length);
    }

    @Test
    @DisplayName("A field whose first character is a newline is quoted but not prefixed")
    void writeCsv_leadingNewlineField_quotesWithoutFormulaPrefix() throws Exception {
        // GIVEN / WHEN
        String csv = write(List.of("h"), List.of(List.of("\nvalue")));

        // THEN
        assertEquals("h\r\n\"\nvalue\"\r\n", csv);
    }
}
