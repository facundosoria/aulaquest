package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.FieldRuleViolationException;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.RowProblem;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader.FileEntry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU93 (spike) - El lector de CSV: lo que es propio del formato (BOM, separador, comillas, numero de fila) y los
 * pasos comunes a toda planilla ({@link TabularItemFileReader}: encabezado y filas vacias). Sin Spring ni mocks.
 */
class CsvItemFileReaderTest {

    private final CsvItemFileReader reader = new CsvItemFileReader();

    @Test
    @DisplayName("HU93: el lector de CSV atiende la extension csv")
    void readsTheCsvExtension() {
        assertThat(reader.extensions()).containsExactly("csv");
    }

    @Test
    @DisplayName("HU93: una comilla sin cerrar es un archivo mal formado, no un 500")
    void anUnclosedQuoteIsAMalformedFile() {
        assertRejected("type,statement\nTRUE_FALSE,\"sin cerrar\n", "file: item_import.file.malformed; row: 2");
    }

    @Test
    @DisplayName("Una comilla mal escapada nombra la fila de la planilla, despues de las filas que si se leyeron")
    void aBadQuoteNamesItsRow() {
        final byte[] file = ("type,statement\nTRUE_FALSE,\"Uno\nen dos lineas\"\n"
                + "TRUE_FALSE,\"imprime \"Hola\" ?\"\n").getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> reader.read(file))
                .isInstanceOfSatisfying(FieldRuleViolationException.class, rejected -> {
                    assertThat(rejected.getReason()).isEqualTo("file: item_import.file.malformed; row: 3");
                    assertThat(rejected.details()).containsEntry("row", 3L);
                });
    }

    @Test
    @DisplayName("HU93: un encabezado repetido es un archivo mal formado")
    void aRepeatedHeaderIsAMalformedFile() {
        assertRejected("type,statement,statement\nTRUE_FALSE,a,b\n", "file: item_import.file.malformed");
    }

    @Test
    @DisplayName("HU93: un archivo que solo tiene espacios o el BOM se rechaza como vacio")
    void aFileWithOnlyBlanksIsEmpty() {
        assertRejected("﻿  \n", "file: item_import.file.empty");
    }

    @Test
    @DisplayName("HU93: falta statement en el encabezado")
    void aMissingStatementColumnIsReported() {
        assertRejected("type,correct_value\nTRUE_FALSE,true\n", "file: item_import.header.missing; columns: statement");
    }

    @Test
    @DisplayName("HU93: las columnas que no existen se informan todas y en orden")
    void unknownColumnsAreReportedSorted() {
        assertRejected("type,statement,respuesta,enunciado\nTRUE_FALSE,a,b,c\n",
                "file: item_import.header.unknown; columns: enunciado, respuesta");
    }

    @Test
    @DisplayName("HU93: un CSV de Excel en Windows-1252 se rechaza entero en lugar de importarse con las tildes rotas")
    void aWindows1252FileIsRejected() {
        final byte[] excel = "type;statement;correct_value\nTRUE_FALSE;¿Cuál es la capital de Perú? Lima;true\n"
                .getBytes(Charset.forName("windows-1252"));

        assertRejectedBytes(excel, "file: item_import.file.encoding");
    }

    @Test
    @DisplayName("HU93: un CSV en Latin-1 tambien se rechaza por codificacion")
    void aLatin1FileIsRejected() {
        final byte[] latin1 = "type,statement,correct_value\nTRUE_FALSE,Año bisiesto,true\n"
                .getBytes(StandardCharsets.ISO_8859_1);

        assertRejectedBytes(latin1, "file: item_import.file.encoding");
    }

    @Test
    @DisplayName("HU93: un CSV en UTF-8 conserva las tildes y los signos de pregunta del enunciado")
    void aUtf8FileKeepsItsAccents() {
        final List<FileEntry> entries = read("type;statement;correct_value\nTRUE_FALSE;¿Cuál es la capital de Perú? Lima;true\n");

        assertThat(entries.getFirst().request().getStatement()).isEqualTo("¿Cuál es la capital de Perú? Lima");
    }

    @Test
    @DisplayName("HU93: un CSV sin tildes es igual en Windows-1252 y en UTF-8, y se importa")
    void anAsciiOnlyFileIsAcceptedWhateverItsEncoding() {
        final byte[] ascii = "type,statement,correct_value\nTRUE_FALSE,HTTP usa TCP,true\n"
                .getBytes(Charset.forName("windows-1252"));

        assertThat(reader.read(ascii)).hasSize(1);
    }

    @Test
    @DisplayName("HU93: el BOM de Excel no ensucia el nombre de la primera columna")
    void theBomDoesNotBreakTheFirstColumn() {
        final List<FileEntry> entries = read("﻿type,statement,correct_value\nTRUE_FALSE,Uno,true\n");

        assertThat(entries).hasSize(1);
        assertThat(entries.getFirst().problems()).isEmpty();
    }

    @Test
    @DisplayName("HU93: las lineas vacias no son entradas y no corren la numeracion")
    void blankLinesAreSkippedWithoutShiftingRowNumbers() {
        final List<FileEntry> entries = read("type,statement,correct_value\n\n,,\nTRUE_FALSE,Uno,true\n");

        assertThat(entries).extracting(FileEntry::rowNumber).containsExactly(4L);
    }

    @Test
    @DisplayName("HU93: las filas vacias que deja Excel al final no son entradas")
    void trailingBlankRowsAreNotEntries() {
        final List<FileEntry> entries = read("type;statement;correct_value\nTRUE_FALSE;Uno;true\n;;\n;;\n;;\n");

        assertThat(entries).hasSize(1);
    }

    @Test
    @DisplayName("HU93: el separador ';' se detecta en el encabezado y una coma queda dentro de la celda")
    void theSemicolonSeparatorIsDetected() {
        final List<FileEntry> entries = read("type;statement;correct_value\nTRUE_FALSE;Uno, dos;true\n");

        assertThat(entries.getFirst().request().getStatement()).isEqualTo("Uno, dos");
    }

    @Test
    @DisplayName("HU93: una celda con un salto de linea sigue siendo una fila: el numero es el que ve el profesor en Excel")
    void aMultilineCellKeepsTheSpreadsheetRowNumber() {
        final List<FileEntry> entries = read("type,statement,instructions\n"
                + "OPEN_ANSWER,Explica,\"Primera linea\nSegunda linea\"\n"
                + "TRUE_FALSE,Siguiente,\n");

        assertThat(entries).extracting(FileEntry::rowNumber).containsExactly(2L, 3L);
        assertThat(entries.getFirst().request().getPayload().path("instructions").asString(""))
                .isEqualTo("Primera linea\nSegunda linea");
    }

    @Test
    @DisplayName("HU93: en un archivo con ';' (Excel en espanol) 1.000 es mil y 3,142 es 3,142")
    void aSemicolonFileReadsSpanishNumbers() {
        final List<FileEntry> entries = read("type;statement;numeric_answer;tolerance\n"
                + "NUMERIC;Metros en un km;1.000;0\nNUMERIC;Pi;3,142;0,001\n");

        assertThat(expectedValues(entries)).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("1000"), new BigDecimal("3.142"));
    }

    @Test
    @DisplayName("HU93: en un archivo con ',' (en ingles) \"1,000\" es mil y 3.142 es 3,142")
    void aCommaFileReadsEnglishNumbers() {
        final List<FileEntry> entries = read("type,statement,numeric_answer,tolerance\n"
                + "NUMERIC,Metros en un km,\"1,000\",0\nNUMERIC,Pi,3.142,0.001\n");

        assertThat(expectedValues(entries)).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("1000"), new BigDecimal("3.142"));
    }

    @Test
    @DisplayName("HU93: un decimal con el separador del otro idioma se rechaza con su columna, no se lee mal")
    void aDecimalWithTheOtherSeparatorIsRejected() {
        final List<FileEntry> entries = read("type;statement;numeric_answer;tolerance\nNUMERIC;P;3.5;0\n");

        assertThat(entries.getFirst().problems())
                .containsExactly(new RowProblem(2, "numeric_answer", "item_import.number.invalid"));
    }

    @Test
    @DisplayName("HU93: los errores del alta se nombran con la columna de la planilla")
    void requestFieldsAreNamedByTheirColumn() {
        assertThat(reader.fieldName("criterion.correct_index")).isEqualTo("correct_option");
        assertThat(reader.fieldName("statement")).isEqualTo("statement");
    }

    private static List<BigDecimal> expectedValues(final List<FileEntry> entries) {
        return entries.stream()
                .map(entry -> entry.request().getCriterion().path("expected_value").decimalValue())
                .toList();
    }

    private List<FileEntry> read(final String file) {
        return reader.read(file.getBytes(StandardCharsets.UTF_8));
    }

    private void assertRejected(final String file, final String message) {
        assertRejectedBytes(file.getBytes(StandardCharsets.UTF_8), message);
    }

    private void assertRejectedBytes(final byte[] file, final String message) {
        assertThatThrownBy(() -> reader.read(file))
                .isInstanceOfSatisfying(ResponseStatusException.class, rejected -> {
                    assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rejected.getReason()).isEqualTo(message);
                });
    }
}
