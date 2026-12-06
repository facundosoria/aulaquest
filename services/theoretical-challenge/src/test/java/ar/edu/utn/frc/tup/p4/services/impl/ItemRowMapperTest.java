package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.RowProblem;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader.FileEntry;
import ar.edu.utn.frc.tup.p4.services.impl.ItemRowMapper.NumberNotation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU93 (spike) - Cada fila de una planilla se convierte en el mismo pedido de alta que manda el front al banco.
 */
class ItemRowMapperTest {

    private static final long ROW = 2;

    @Test
    @DisplayName("HU93: una opcion multiple arma options en orden y pasa correct_option de 1 a 0")
    void multipleChoiceBuildsOptionsAndZeroBasedIndex() {
        final ItemRequestDto request = mapped(row("MULTIPLE_CHOICE", "Que estructura es LIFO?",
                "option_1", "Cola", "option_2", "Pila", "option_3", "", "option_4", "Arbol", "correct_option", "2"));

        assertThat(request.getType()).isEqualTo(ItemType.MULTIPLE_CHOICE);
        assertThat(request.getPayload().toString()).isEqualTo("{\"options\":[\"Cola\",\"Pila\",\"Arbol\"]}");
        assertThat(request.getCriterion().path("correct_index").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("HU93: un verdadero/falso lee correct_value sin importar mayusculas")
    void trueFalseReadsTheValue() {
        final ItemRequestDto request = mapped(row("TRUE_FALSE", "HTTP usa TCP", "correct_value", "TRUE"));

        assertThat(request.getPayload().isEmpty()).isTrue();
        assertThat(request.getCriterion().path("correct_value").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("HU93: una respuesta corta separa accepted_answers por | y descarta las vacias")
    void shortAnswerSplitsTheAnswers() {
        final ItemRequestDto request = mapped(row("SHORT_ANSWER", "Capital de Francia",
                "accepted_answers", " Paris | paris ||"));

        assertThat(request.getCriterion().path("answers").toString()).isEqualTo("[\"Paris\",\"paris\"]");
    }

    @Test
    @DisplayName("HU93: una numerica acepta la coma decimal de Excel en espanol")
    void numericAcceptsDecimalComma() {
        final ItemRequestDto request = mapped(row("NUMERIC", "Valor de pi con dos decimales",
                "numeric_answer", "3,14", "tolerance", "0,01"));

        assertThat(request.getCriterion().path("expected_value").decimalValue()).isEqualByComparingTo("3.14");
        assertThat(request.getCriterion().path("tolerance").decimalValue()).isEqualByComparingTo("0.01");
    }

    @Test
    @DisplayName("HU93: una respuesta abierta lleva las instrucciones y no tiene criterio")
    void openAnswerHasInstructionsAndNoCriterion() {
        final ItemRequestDto request = mapped(row("OPEN_ANSWER", "Explica la herencia",
                "instructions", "Con un ejemplo"));

        assertThat(request.getPayload().path("instructions").asString("")).isEqualTo("Con un ejemplo");
        assertThat(request.getCriterion()).isNull();
    }

    @Test
    @DisplayName("HU93 escenario 3: un tipo diferido se rechaza con el mismo codigo que el alta manual (HU13)")
    void deferredTypeIsRejectedAsInHu13() {
        assertThat(problem(row("CONVERSATION", "Que opinas?")))
                .isEqualTo(new RowProblem(ROW, "type", "item.type.deferred"));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"multiple_choice", "MULTIPLECHOICE", "opcion_multiple"})
    @DisplayName("HU93: un tipo escrito distinto del valor exacto es desconocido (campo unico, HU #7289)")
    void anyOtherSpellingIsUnknown(final String type) {
        assertThat(problem(row(type, "Una pregunta")).rule()).isEqualTo("item_import.type.unknown");
    }

    @Test
    @DisplayName("HU93: un tipo del banco que no entra en una fila de CSV se rechaza como no admitido")
    void bankTypeThatDoesNotFitARowIsNotSupported() {
        assertThat(problem(row("CLOZE", "Completa los huecos")).rule()).isEqualTo("item_import.type.not_supported");
    }

    @Test
    @DisplayName("HU93: sin type la fila se rechaza con el mismo codigo que el alta manual")
    void missingTypeIsRequired() {
        assertThat(problem(row("", "Una pregunta"))).isEqualTo(new RowProblem(ROW, "type", "item.type.required"));
    }

    @Test
    @DisplayName("HU93: un correct_option que no es numero nombra esa columna")
    void correctOptionThatIsNotANumber() {
        assertThat(problem(row("MULTIPLE_CHOICE", "P", "option_1", "A", "option_2", "B", "correct_option", "B")))
                .isEqualTo(new RowProblem(ROW, "correct_option", "item_import.correct_option.invalid"));
    }

    @Test
    @DisplayName("HU93: un correct_value que no es true ni false se rechaza (sin traducciones, HU #7289)")
    void correctValueOnlyAcceptsTrueOrFalse() {
        assertThat(problem(row("TRUE_FALSE", "P", "correct_value", "verdadero")))
                .isEqualTo(new RowProblem(ROW, "correct_value", "item_import.correct_value.invalid"));
    }

    @Test
    @DisplayName("HU93: un numero ilegible nombra su columna")
    void unreadableNumberNamesItsColumn() {
        assertThat(problem(row("NUMERIC", "P", "numeric_answer", "tres", "tolerance", "0")))
                .isEqualTo(new RowProblem(ROW, "numeric_answer", "item_import.number.invalid"));
    }

    @Test
    @DisplayName("HU93 escenario 1: la misma pregunta da el mismo origin, venga de la fila que venga")
    void theSameContentGivesTheSameOrigin() {
        final ItemRequestDto first = mapped(row("TRUE_FALSE", "HTTP usa TCP", "correct_value", "true"));
        final ItemRequestDto again = entry(40, row("TRUE_FALSE", " HTTP usa TCP ",
                "correct_value", "true")).request();

        assertThat(again.getOrigin()).isEqualTo(first.getOrigin());
        assertThat(first.getOrigin().position()).isEqualTo(ItemRowMapper.ORIGIN_POSITION);
    }

    @Test
    @DisplayName("HU93 + HU91: el origin de una pregunta importada va sin cohorte, porque no viene de un pedido de generacion")
    void theOriginHasNoCohort() {
        final ItemRequestDto request = mapped(row("TRUE_FALSE", "HTTP usa TCP", "correct_value", "true"));

        assertThat(request.getOrigin().courseCohortId()).isNull();
    }

    @Test
    @DisplayName("HU93: cambiar la clave cambia el origin, porque ya es otra pregunta")
    void anotherKeyGivesAnotherOrigin() {
        final ItemRequestDto right = mapped(row("TRUE_FALSE", "HTTP usa TCP", "correct_value", "true"));
        final ItemRequestDto wrong = mapped(row("TRUE_FALSE", "HTTP usa TCP", "correct_value", "false"));

        assertThat(wrong.getOrigin().generationRequestId()).isNotEqualTo(right.getOrigin().generationRequestId());
    }

    @Test
    @DisplayName("HU93: los campos del alta se informan con el nombre de la columna del CSV")
    void validatorFieldsAreNamedByTheirColumn() {
        assertThat(ItemRowMapper.columnOf("criterion.correct_index")).isEqualTo("correct_option");
        assertThat(ItemRowMapper.columnOf("criterion.answers")).isEqualTo("accepted_answers");
        assertThat(ItemRowMapper.columnOf("payload.options")).isEqualTo("options");
        assertThat(ItemRowMapper.columnOf("statement")).isEqualTo("statement");
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = ItemType.class, mode = EnumSource.Mode.EXCLUDE,
            names = {"MULTIPLE_CHOICE", "TRUE_FALSE", "SHORT_ANSWER", "NUMERIC", "OPEN_ANSWER", "MATCHING", "ORDERING"})
    @DisplayName("HU93: todo tipo del banco que no entra en una fila de CSV se rechaza como no admitido")
    void everyTypeThatDoesNotFitARowIsNotSupported(final ItemType type) {
        assertThat(problem(row(type.name(), "Una pregunta")))
                .isEqualTo(new RowProblem(ROW, "type", "item_import.type.not_supported"));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = ItemType.class, names = {"MULTIPLE_CHOICE", "TRUE_FALSE", "SHORT_ANSWER", "NUMERIC",
            "OPEN_ANSWER"})
    @DisplayName("HU93: los cinco tipos admitidos se arman aunque la fila venga sin sus datos (las reglas son del alta)")
    void theFiveSupportedTypesAreBuiltEvenWithoutTheirData(final ItemType type) {
        final FileEntry mapped = entry(ROW, row(type.name(), "Una pregunta"));

        assertThat(mapped.problems()).isEmpty();
        assertThat(mapped.request().getType()).isEqualTo(type);
        assertThat(ItemRowMapper.SUPPORTED_TYPES).contains(type);
    }

    @Test
    @DisplayName("HU93: una opcion multiple lee las seis columnas de opciones")
    void multipleChoiceReadsTheSixOptions() {
        final ItemRequestDto request = mapped(row("MULTIPLE_CHOICE", "Elegi la sexta", "option_1", "A", "option_2", "B",
                "option_3", "C", "option_4", "D", "option_5", "E", "option_6", "F", "correct_option", "6"));

        assertThat(request.getPayload().path("options").size()).isEqualTo(ItemRowMapper.MAX_OPTIONS);
        assertThat(request.getCriterion().path("correct_index").asInt()).isEqualTo(5);
    }

    @Test
    @DisplayName("HU93: una opcion multiple sin correct_option no inventa la clave; la exige el validador del alta")
    void multipleChoiceWithoutCorrectOptionLeavesTheKeyToTheValidator() {
        final ItemRequestDto request = mapped(row("MULTIPLE_CHOICE", "P", "option_1", "A", "option_2", "B"));

        assertThat(request.getCriterion().has("correct_index")).isFalse();
    }

    @Test
    @DisplayName("HU93: un verdadero/falso sin correct_value no inventa la respuesta")
    void trueFalseWithoutValueLeavesTheKeyToTheValidator() {
        final ItemRequestDto request = mapped(row("TRUE_FALSE", "P", "correct_value", "  "));

        assertThat(request.getCriterion().has("correct_value")).isFalse();
    }

    @Test
    @DisplayName("HU93: las columnas que el tipo no usa se ignoran")
    void columnsTheTypeDoesNotUseAreIgnored() {
        final ItemRequestDto request = mapped(row("TRUE_FALSE", "P", "correct_value", "false", "option_1", "A",
                "numeric_answer", "4", "instructions", "Algo"));

        assertThat(request.getPayload().isEmpty()).isTrue();
        assertThat(request.getCriterion().toString()).isEqualTo("{\"correct_value\":false}");
    }

    @Test
    @DisplayName("HU93: una numerica sin tolerancia no la inventa; la exige el validador del alta")
    void numericWithoutToleranceLeavesItToTheValidator() {
        final ItemRequestDto request = mapped(row("NUMERIC", "P", "numeric_answer", "8"));

        assertThat(request.getCriterion().has("tolerance")).isFalse();
        assertThat(request.getCriterion().path("expected_value").decimalValue()).isEqualByComparingTo("8");
    }

    @Test
    @DisplayName("HU93: una numerica informa los dos numeros ilegibles, no solo el primero")
    void numericReportsBothUnreadableNumbers() {
        final FileEntry mapped = entry(ROW, row("NUMERIC", "P",
                "numeric_answer", "ocho", "tolerance", "poca"));

        assertThat(mapped.request().getPayload()).isNull();
        assertThat(mapped.problems()).containsExactly(
                new RowProblem(ROW, "numeric_answer", "item_import.number.invalid"),
                new RowProblem(ROW, "tolerance", "item_import.number.invalid"));
    }

    @Test
    @DisplayName("HU93: el enunciado se guarda sin los espacios de los bordes de la celda")
    void theStatementIsTrimmed() {
        assertThat(mapped(row("OPEN_ANSWER", "  Explica  ", "instructions", " Breve ")).getStatement())
                .isEqualTo("Explica");
    }

    @Test
    @DisplayName("HU93: el mismo enunciado en otro tipo es otra pregunta y da otro origin")
    void theSameStatementInAnotherTypeGivesAnotherOrigin() {
        final ItemRequestDto shortAnswer = mapped(row("SHORT_ANSWER", "Capital de Francia", "accepted_answers", "Paris"));
        final ItemRequestDto open = mapped(row("OPEN_ANSWER", "Capital de Francia", "instructions", "Paris"));

        assertThat(open.getOrigin().generationRequestId()).isNotEqualTo(shortAnswer.getOrigin().generationRequestId());
    }

    @Test
    @DisplayName("HU93: el origin es una funcion pura del contenido")
    void theOriginIsAPureFunctionOfTheContent() {
        final ItemRequestDto request = mapped(row("TRUE_FALSE", "HTTP usa TCP", "correct_value", "true"));

        assertThat(ItemRowMapper.originOf(ItemType.TRUE_FALSE, "HTTP usa TCP", request.getPayload(),
                request.getCriterion())).isEqualTo(request.getOrigin().generationRequestId());
    }

    @Test
    @DisplayName("HU93: un campo del alta que no sale de una columna se informa tal cual")
    void aFieldWithoutColumnIsReportedAsIs() {
        assertThat(ItemRowMapper.columnOf("criterion.scoring.floor")).isEqualTo("criterion.scoring.floor");
    }

    @Test
    @DisplayName("HU93: el archivo reconoce exactamente las veintiuna columnas, con emparejar, ordenar, categoria y rubrica")
    void theFileKnowsExactlyTheTwentyOneDocumentedColumns() {
        assertThat(ItemRowMapper.COLUMNS).containsExactlyInAnyOrder("type", "statement", "option_1", "option_2",
                "option_3", "option_4", "option_5", "option_6", "correct_option", "correct_value", "accepted_answers",
                "numeric_answer", "tolerance", "instructions", "matching_pairs", "matching_distractors", "ordering_items",
                "category", "subcategory", "rubric", "ai_correction");
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', value = {"1.000|1000", "1.234,56|1234.56", "3,142|3.142", "1,4142|1.4142",
        "0,125|0.125", "1000|1000", "12.345.678,9|12345678.9", "-2,5|-2.5", "+7|7"})
    @DisplayName("HU93: en una planilla en espanol el punto es de miles y la coma decimal, con cualquier cantidad de decimales")
    void spanishNumbersAreRead(final String raw, final String expected) {
        assertThat(expectedValue(NumberNotation.DECIMAL_COMMA, raw)).isEqualByComparingTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', value = {"1,000|1000", "1,234.56|1234.56", "3.142|3.142", "1.4142|1.4142",
        "0.125|0.125", "1000|1000", "12,345,678.9|12345678.9", "-2.5|-2.5"})
    @DisplayName("HU93: en una planilla en ingles la coma es de miles y el punto decimal (tambien las celdas de un XLSX)")
    void englishNumbersAreRead(final String raw, final String expected) {
        assertThat(expectedValue(NumberNotation.DECIMAL_POINT, raw)).isEqualByComparingTo(expected);
    }

    @Test
    @DisplayName("HU93: en Excel en espanol 1.000 es mil, no uno (revision del PR #101)")
    void aThousandInSpanishIsAThousand() {
        assertThat(expectedValue(NumberNotation.DECIMAL_COMMA, "1.000")).isEqualByComparingTo("1000");
    }

    @Test
    @DisplayName("HU93: tres decimales se leen en las dos convenciones: 3,142 y 3.142 son la misma respuesta")
    void threeDecimalsAreReadInBothConventions() {
        assertThat(expectedValue(NumberNotation.DECIMAL_COMMA, "3,142")).isEqualByComparingTo("3.142");
        assertThat(expectedValue(NumberNotation.DECIMAL_POINT, "3.142")).isEqualByComparingTo("3.142");
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"3.5", "1.00", "1.0000", "1.000.00", "1,000,5", "1.000,", ",5", "1e3", "tres"})
    @DisplayName("HU93: en espanol, lo que no esta escrito como en la convencion se rechaza en lugar de adivinar")
    void malformedSpanishNumbersAreRejected(final String raw) {
        assertThat(numberProblems(NumberNotation.DECIMAL_COMMA, raw))
                .containsExactly(new RowProblem(ROW, "numeric_answer", "item_import.number.invalid"));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"3,5", "1,00", "1,0000", "1.000,5", "1.000.000"})
    @DisplayName("HU93: en ingles, lo que no esta escrito como en la convencion se rechaza en lugar de adivinar")
    void malformedEnglishNumbersAreRejected(final String raw) {
        assertThat(numberProblems(NumberNotation.DECIMAL_POINT, raw))
                .containsExactly(new RowProblem(ROW, "numeric_answer", "item_import.number.invalid"));
    }

    @Test
    @DisplayName("HU93: la tolerancia sigue la misma convencion y nombra su columna si esta mal escrita")
    void theToleranceFollowsTheSameConvention() {
        final FileEntry entry = ItemRowMapper.map(ROW, row("NUMERIC", "P", "numeric_answer", "8", "tolerance", "0.5"),
                NumberNotation.DECIMAL_COMMA);

        assertThat(entry.problems()).containsExactly(new RowProblem(ROW, "tolerance", "item_import.number.invalid"));
    }

    @Test
    @DisplayName("HU93: una fila rechazada conserva su numero de fila en la entrada y en cada problema")
    void aRejectedRowKeepsItsNumber() {
        final FileEntry entry = entry(17, row("CONVERSATION", "Que opinas?"));

        assertThat(entry.rowNumber()).isEqualTo(17);
        assertThat(entry.problems()).extracting(RowProblem::rowNumber).containsOnly(17L);
    }

    @Test
    @DisplayName("Una fila rechazada conserva el tipo y el enunciado leidos, para mostrarla en la previsualizacion")
    void aRejectedRowKeepsWhatItRead() {
        final FileEntry numeric = entry(ROW, row("NUMERIC", "Pi", "numeric_answer", "3,14 rad", "tolerance", "0"));
        final FileEntry unknown = entry(ROW, row("UNKNOWN_TYPE", "Sin tipo"));

        assertThat(numeric.problems()).isNotEmpty();
        assertThat(numeric.request().getType()).isEqualTo(ItemType.NUMERIC);
        assertThat(numeric.request().getStatement()).isEqualTo("Pi");
        assertThat(unknown.problems()).isNotEmpty();
        assertThat(unknown.request().getType()).isNull();
        assertThat(unknown.request().getStatement()).isEqualTo("Sin tipo");
    }

    private static FileEntry entry(final long rowNumber, final Map<String, String> cells) {
        return ItemRowMapper.map(rowNumber, cells, NumberNotation.DECIMAL_COMMA);
    }

    private static BigDecimal expectedValue(final NumberNotation notation, final String raw) {
        final FileEntry entry = ItemRowMapper.map(ROW, row("NUMERIC", "P", "numeric_answer", raw, "tolerance", "0"),
                notation);
        assertThat(entry.problems()).isEmpty();
        return entry.request().getCriterion().path("expected_value").decimalValue();
    }

    private static List<RowProblem> numberProblems(final NumberNotation notation, final String raw) {
        final FileEntry entry = ItemRowMapper.map(ROW, row("NUMERIC", "P", "numeric_answer", raw, "tolerance", "0"),
                notation);
        assertThat(entry.request().getPayload()).isNull();
        return entry.problems();
    }

    private static ItemRequestDto mapped(final Map<String, String> cells) {
        final FileEntry mapped = entry(ROW, cells);
        assertThat(mapped.problems()).isEmpty();
        return mapped.request();
    }

    private static RowProblem problem(final Map<String, String> cells) {
        final FileEntry mapped = entry(ROW, cells);
        assertThat(mapped.request().getPayload()).isNull();
        assertThat(mapped.problems()).hasSize(1);
        return mapped.problems().getFirst();
    }

    private static Map<String, String> row(final String type, final String statement, final String... columns) {
        final Map<String, String> cells = new HashMap<>();
        cells.put("type", type);
        cells.put("statement", statement);
        for (int index = 0; index < columns.length; index += 2) {
            cells.put(columns[index], columns[index + 1]);
        }
        return cells;
    }
}
