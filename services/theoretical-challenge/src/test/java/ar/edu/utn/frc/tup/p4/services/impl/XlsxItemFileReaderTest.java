package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.RowProblem;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader.FileEntry;
import ar.edu.utn.frc.tup.p4.services.impl.XlsxTestFiles.Formula;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU108 - El lector de XLSX (#8208): lo propio del formato (primera hoja, tipos de celda, formulas, numeros escritos
 * como texto, limites contra zip bomb) sobre los pasos comunes a toda planilla ({@link TabularItemFileReader}).
 * Sin Spring ni mocks: cada libro se arma en memoria con {@link XlsxTestFiles}.
 */
class XlsxItemFileReaderTest {

    /** El tope de preguntas de los tests, chico para probar el corte sin armar 200 filas. */
    private static final int MAX_QUESTIONS = 3;

    private static final List<String> NUMERIC_HEADER = List.of("type", "statement", "numeric_answer", "tolerance");

    private final XlsxItemFileReader reader = new XlsxItemFileReader(MAX_QUESTIONS);

    @Test
    @DisplayName("HU108: el lector de XLSX atiende la extension xlsx, y no el xls de Excel 97-2003")
    void readsTheXlsxExtension() {
        assertThat(reader.extensions()).containsExactly("xlsx");
    }

    @Test
    @DisplayName("HU108-CA2: un XLSX arma los 5 tipos con las mismas columnas que el CSV")
    void theFiveTypesAreReadWithTheCsvColumns() {
        final byte[] xlsx = XlsxTestFiles.of(
                List.of("type", "statement", "option_1", "option_2", "option_3", "correct_option", "correct_value",
                        "accepted_answers", "numeric_answer", "tolerance", "instructions"),
                row("MULTIPLE_CHOICE", "Capital de Francia", "Paris", "Roma", "Madrid", 1),
                row("TRUE_FALSE", "HTTP usa TCP", null, null, null, null, true),
                row("SHORT_ANSWER", "Lenguaje de Spring", null, null, null, null, null, "Java|java"),
                row("NUMERIC", "Pi", null, null, null, null, null, null, 3.142, 0.001),
                row("OPEN_ANSWER", "Explica REST", null, null, null, null, null, null, null, null, "Con ejemplos"));

        final List<FileEntry> entries = new XlsxItemFileReader(200).read(xlsx);

        assertThat(entries).allSatisfy(entry -> assertThat(entry.problems()).isEmpty());
        assertThat(entries).extracting(entry -> entry.request().getType()).containsExactly(ItemType.MULTIPLE_CHOICE,
                ItemType.TRUE_FALSE, ItemType.SHORT_ANSWER, ItemType.NUMERIC, ItemType.OPEN_ANSWER);
        assertThat(entries.get(0).request().getCriterion().path("correct_index").asInt()).isZero();
        assertThat(entries.get(1).request().getCriterion().path("correct_value").asBoolean()).isTrue();
        assertThat(entries.get(2).request().getCriterion().path("answers")).hasSize(2);
        assertThat(entries.get(4).request().getPayload().path("instructions").asString("")).isEqualTo("Con ejemplos");
    }

    @Test
    @DisplayName("HU108: la misma pregunta da el mismo origin en un XLSX y en un CSV, asi que no se importa dos veces")
    void theSameQuestionHasTheSameOriginInXlsxAndCsv() {
        final FileEntry xlsx = reader.read(XlsxTestFiles.of(NUMERIC_HEADER, row("NUMERIC", "Pi", 3.142, 0.001)))
                .getFirst();
        final FileEntry csv = new CsvItemFileReader()
                .read("type,statement,numeric_answer,tolerance\nNUMERIC,Pi,3.142,0.001\n".getBytes(StandardCharsets.UTF_8))
                .getFirst();

        assertThat(xlsx.request().getOrigin()).isEqualTo(csv.request().getOrigin());
    }

    @Test
    @DisplayName("HU108: una celda numerica se lee con su tipo, sin separador de miles que adivinar: 1000 es mil")
    void numericCellsAreReadWithTheirType() {
        final List<FileEntry> entries = reader.read(XlsxTestFiles.of(NUMERIC_HEADER,
                row("NUMERIC", "Metros en un km", 1000, 0), row("NUMERIC", "Pi", 3.142, 0.001)));

        assertThat(expectedValues(entries)).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("1000"), new BigDecimal("3.142"));
    }

    @ParameterizedTest(name = "\"{0}\" escrito como texto es {1}")
    @CsvSource(delimiter = '|', value = {
        "3,5|3.5",
        "3.5|3.5",
        "1.234,5|1234.5",
        "1,234.5|1234.5",
        "42|42",
        "-0,25|-0.25"
    })
    @DisplayName("HU108: un numero escrito como texto se lee si una sola convencion lo entiende, o si las dos coinciden")
    void anUnambiguousNumberWrittenAsTextIsRead(final String written, final String expected) {
        final List<FileEntry> entries = reader.read(XlsxTestFiles.of(NUMERIC_HEADER, row("NUMERIC", "N", written, "0")));

        assertThat(entries.getFirst().problems()).isEmpty();
        assertThat(expectedValues(entries).getFirst()).isEqualByComparingTo(expected);
    }

    @ParameterizedTest(name = "\"{0}\" escrito como texto es ambiguo")
    @CsvSource(delimiter = '|', value = {"1.000", "3,142", "12.345"})
    @DisplayName("HU108: un numero escrito como texto que es mil en espanol y uno en ingles se rechaza, nunca se adivina")
    void anAmbiguousNumberWrittenAsTextIsRejected(final String written) {
        final List<FileEntry> entries = reader.read(XlsxTestFiles.of(NUMERIC_HEADER, row("NUMERIC", "N", written, 0)));

        assertThat(entries.getFirst().problems())
                .containsExactly(new RowProblem(2, "numeric_answer", "item_import.number.ambiguous"));
    }

    @Test
    @DisplayName("HU108: un texto que no es un numero en ninguna convencion se rechaza como cualquier numero mal escrito")
    void textThatIsNoNumberIsInvalid() {
        final List<FileEntry> entries = reader.read(XlsxTestFiles.of(NUMERIC_HEADER, row("NUMERIC", "N", "tres", 0)));

        assertThat(entries.getFirst().problems())
                .containsExactly(new RowProblem(2, "numeric_answer", "item_import.number.invalid"));
    }

    @Test
    @DisplayName("HU108: de una formula se toma el resultado guardado y nunca la formula")
    void aFormulaIsReadAsItsValue() {
        final List<FileEntry> entries = reader.read(XlsxTestFiles.of(NUMERIC_HEADER,
                row("NUMERIC", new Formula("\"Cuanto es \"&\"2+2\""), new Formula("2+2"), new Formula("1/4"))));

        assertThat(entries.getFirst().request().getStatement()).isEqualTo("Cuanto es 2+2");
        assertThat(expectedValues(entries).getFirst()).isEqualByComparingTo("4");
        assertThat(entries.getFirst().request().getCriterion().path("tolerance").decimalValue())
                .isEqualByComparingTo("0.25");
    }

    @Test
    @DisplayName("HU108-CA3: una celda con error de Excel rechaza su fila con la columna, y las demas se leen")
    void aCellWithAnExcelErrorRejectsItsRow() {
        final List<FileEntry> entries = reader.read(XlsxTestFiles.of(NUMERIC_HEADER,
                row("NUMERIC", "Con error", XlsxTestFiles.ERROR, 0), row("NUMERIC", "Bien", 1, 0)));

        assertThat(entries.get(0).problems())
                .containsExactly(new RowProblem(2, "numeric_answer", "item_import.cell.error"));
        assertThat(entries.get(1).problems()).isEmpty();
    }

    @Test
    @DisplayName("HU108: los textos escritos dentro de la celda (inlineStr) se leen igual que los compartidos")
    void inlineTextIsRead() {
        final List<FileEntry> entries = reader.read(XlsxTestFiles.withInlineText(
                List.of("type", "statement", "correct_value"), row("TRUE_FALSE", "¿Cuál es la capital de Perú? Lima", "true")));

        assertThat(entries.getFirst().request().getStatement()).isEqualTo("¿Cuál es la capital de Perú? Lima");
    }

    @Test
    @DisplayName("HU108: el numero de fila es el de Excel: las filas vacias no son entradas y no corren la numeracion")
    void rowNumbersAreTheSpreadsheetOnes() {
        final List<FileEntry> entries = reader.read(XlsxTestFiles.of(List.of("type", "statement", "correct_value"),
                null, row("TRUE_FALSE", "Uno", true), null, null, row("TRUE_FALSE", "Dos", false)));

        assertThat(entries).extracting(FileEntry::rowNumber).containsExactly(3L, 6L);
    }

    @Test
    @DisplayName("HU108: solo se lee la primera hoja")
    void onlyTheFirstSheetIsRead() {
        final byte[] xlsx = XlsxTestFiles.withSheets(
                List.of(List.of("type", "statement", "correct_value"), row("TRUE_FALSE", "Primera", true)),
                List.of(List.of("type", "statement", "correct_value"), row("TRUE_FALSE", "Segunda", true)));

        assertThat(reader.read(xlsx)).extracting(entry -> entry.request().getStatement()).containsExactly("Primera");
    }

    @Test
    @DisplayName("HU108: una columna sin nombre y sin datos se ignora, como las que deja Excel con formato")
    void anUnnamedColumnWithoutDataIsIgnored() {
        final List<FileEntry> entries = reader.read(XlsxTestFiles.of(
                Arrays.asList("type", "statement", null, "correct_value"), row("TRUE_FALSE", "Uno", null, true)));

        assertThat(entries.getFirst().problems()).isEmpty();
    }

    @Test
    @DisplayName("HU108-CA5: una columna sin nombre con datos rechaza el archivo nombrandola por su letra")
    void anUnnamedColumnWithDataIsRejectedByItsLetter() {
        assertRejected(XlsxTestFiles.of(Arrays.asList("type", "statement", null, "correct_value"),
                row("TRUE_FALSE", "Uno", "dato suelto", true)), "file: item_import.header.unknown; columns: C");
    }

    @Test
    @DisplayName("HU108-CA5: las columnas obligatorias y desconocidas se validan igual que en el CSV")
    void theHeaderIsCheckedAsInTheCsv() {
        assertRejected(XlsxTestFiles.of(List.of("type", "correct_value"), row("TRUE_FALSE", true)),
                "file: item_import.header.missing; columns: statement");
        assertRejected(XlsxTestFiles.of(List.of("type", "statement", "enunciado"), row("TRUE_FALSE", "a", "b")),
                "file: item_import.header.unknown; columns: enunciado");
    }

    @Test
    @DisplayName("HU108-CA5: un encabezado repetido es un archivo mal formado, igual que en el CSV")
    void aRepeatedHeaderIsMalformed() {
        assertRejected(XlsxTestFiles.of(List.of("type", "statement", "statement"), row("TRUE_FALSE", "a", "b")),
                "file: item_import.file.malformed");
    }

    @Test
    @DisplayName("HU108-CA5: un libro sin datos en la primera hoja se rechaza como vacio")
    void aWorkbookWithoutDataIsEmpty() {
        assertRejected(XlsxTestFiles.of(), "file: item_import.file.empty");
    }

    @Test
    @DisplayName("HU108: un libro con solo el encabezado no tiene preguntas, igual que un CSV")
    void aHeaderOnlyWorkbookHasNoEntries() {
        assertThat(reader.read(XlsxTestFiles.of(List.of("type", "statement")))).isEmpty();
    }

    @Test
    @DisplayName("HU108-CA5: un CSV renombrado a .xlsx, o bytes que no son un XLSX, son un archivo mal formado")
    void somethingThatIsNotAnXlsxIsMalformed() {
        assertRejected("type,statement\nTRUE_FALSE,a\n".getBytes(StandardCharsets.UTF_8), "file: item_import.file.malformed");
        assertRejected(new byte[] {0x50, 0x4B, 0x03, 0x04, 1, 2, 3}, "file: item_import.file.malformed");
    }

    @Test
    @DisplayName("HU108: un XLSX con una entrada que se expande mas de cien veces (zip bomb) se rechaza sin leerla")
    void aZipBombIsRejected() {
        final byte[] valid = XlsxTestFiles.of(List.of("type", "statement", "correct_value"), row("TRUE_FALSE", "a", true));

        assertRejected(XlsxTestFiles.withBomb(valid, 4 * 1024 * 1024), "file: item_import.file.malformed");
    }

    @Test
    @DisplayName("HU108-CA5: la lectura corta al pasar el tope de preguntas, sin recorrer el resto de la hoja")
    void readingStopsPastTheQuestionLimit() {
        final List<Object> question = row("TRUE_FALSE", "a", "true");

        assertThat(reader.read(XlsxTestFiles.of(List.of("type", "statement", "correct_value"), question, question,
                question))).hasSize(MAX_QUESTIONS);
        assertRejected(XlsxTestFiles.of(List.of("type", "statement", "correct_value"), question, question, question,
                question), "file: item_import.too_many_rows; max: 3");
    }

    @Test
    @DisplayName("HU108: los errores del alta se nombran con la columna de la planilla, como en el CSV")
    void requestFieldsAreNamedByTheirColumn() {
        assertThat(reader.fieldName("criterion.correct_index")).isEqualTo("correct_option");
    }

    @ParameterizedTest(name = "la columna {0} es {1}")
    @CsvSource({"0,A", "2,C", "25,Z", "26,AA", "27,AB", "701,ZZ", "702,AAA"})
    @DisplayName("HU108: las referencias de Excel van y vuelven entre letra y posicion")
    void columnLettersRoundTrip(final int position, final String letter) {
        assertThat(XlsxCell.letterOf(position)).isEqualTo(letter);
        assertThat(XlsxCell.columnOf(letter + "12")).isEqualTo(position);
    }

    /** Una fila con celdas sin crear donde va {@code null}. */
    private static List<Object> row(final Object... values) {
        return Arrays.asList(values);
    }

    private static List<BigDecimal> expectedValues(final List<FileEntry> entries) {
        return entries.stream()
                .map(entry -> entry.request().getCriterion().path("expected_value").decimalValue())
                .toList();
    }

    private void assertRejected(final byte[] file, final String message) {
        assertThatThrownBy(() -> reader.read(file))
                .isInstanceOfSatisfying(ResponseStatusException.class, rejected -> {
                    assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rejected.getReason()).isEqualTo(message);
                });
    }
}
