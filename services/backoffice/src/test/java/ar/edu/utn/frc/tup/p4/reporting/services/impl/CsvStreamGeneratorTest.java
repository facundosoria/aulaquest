package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Tag("unit")
class CsvStreamGeneratorTest {

    private CsvStreamGeneratorImpl csvStreamGenerator;

    @BeforeEach
    void setUp() {
        csvStreamGenerator = new CsvStreamGeneratorImpl();
    }

    @Test
    @DisplayName("writeCsv writes simple headers and rows with CRLF terminator")
    void writeCsv_simpleRows_success() throws IOException {
        // GIVEN
        List<String> headers = List.of("studentId", "courseId", "riskLevel");
        List<List<String>> rows = List.of(
                List.of("std-1", "CS-101", "GREEN"),
                List.of("std-2", "CS-101", "RED")
        );
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        // WHEN
        csvStreamGenerator.writeCsv(headers, rows, out);

        // THEN
        String expected = "studentId,courseId,riskLevel\r\n"
                + "std-1,CS-101,GREEN\r\n"
                + "std-2,CS-101,RED\r\n";
        assertEquals(expected, out.toString(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("writeCsv escapes fields containing commas, quotes, and newlines per RFC 4180")
    void writeCsv_specialCharacters_escapedCorrectly() throws IOException {
        // GIVEN
        List<String> headers = List.of("name", "description", "score");
        List<List<String>> rows = List.of(
                List.of("John, Jr.", "Said \"Hello\"", "100"),
                List.of("Line\nBreak", "Multi\r\nLine", "80")
        );
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        // WHEN
        csvStreamGenerator.writeCsv(headers, rows, out);

        // THEN
        String expected = "name,description,score\r\n"
                + "\"John, Jr.\",\"Said \"\"Hello\"\"\",100\r\n"
                + "\"Line\nBreak\",\"Multi\r\nLine\",80\r\n";
        assertEquals(expected, out.toString(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("writeCsv neutralizes formulas starting with =, +, -, @, tab, cr per OWASP CWE-1236")
    void writeCsv_formulaInjection_neutralizedWithSingleQuote() throws IOException {
        // GIVEN
        List<String> headers = List.of("studentId", "formulaField");
        List<List<String>> rows = List.of(
                List.of("=cmd|'/C calc'!A0", "+SUM(A1:A10)"),
                List.of("-1+1", "@SUM(B1:B10)"),
                List.of("\tTAB_MALICIOUS", "Normal text")
        );
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        // WHEN
        csvStreamGenerator.writeCsv(headers, rows, out);

        // THEN
        String expected = "studentId,formulaField\r\n"
                + "'=cmd|'/C calc'!A0,'+SUM(A1:A10)\r\n"
                + "'-1+1,'@SUM(B1:B10)\r\n"
                + "'\tTAB_MALICIOUS,Normal text\r\n";
        assertEquals(expected, out.toString(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("writeCsv handles null fields and null rows gracefully")
    void writeCsv_nullFields_renderedAsEmpty() throws IOException {
        // GIVEN
        List<String> headers = List.of("id", "value");
        List<List<String>> rows = List.of(
                List.of("1", ""),
                Arrays.asList("2", null)
        );
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        // WHEN
        csvStreamGenerator.writeCsv(headers, rows, out);

        // THEN
        String expected = "id,value\r\n"
                + "1,\r\n"
                + "2,\r\n";
        assertEquals(expected, out.toString(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("writeCsv throws IllegalArgumentException when OutputStream is null")
    void writeCsv_nullOutputStream_throwsException() {
        // GIVEN
        List<String> headers = List.of("id");
        List<List<String>> rows = List.of();

        // WHEN
        Executable action = () -> csvStreamGenerator.writeCsv(headers, rows, null);

        // THEN
        assertThrows(IllegalArgumentException.class, action);
    }

    @Test
    @DisplayName("generateCsvBytes returns byte array matching generated CSV string")
    void generateCsvBytes_validInputs_returnsCorrectBytes() {
        // GIVEN
        List<String> headers = List.of("col1", "col2");
        List<List<String>> rows = List.of(List.of("val1", "val2"));

        // WHEN
        byte[] bytes = csvStreamGenerator.generateCsvBytes(headers, rows);

        // THEN
        assertNotNull(bytes);
        String result = new String(bytes, StandardCharsets.UTF_8);
        assertEquals("﻿col1,col2\r\nval1,val2\r\n", result);
    }
}
