package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.RowProblem;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader.FileEntry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

/** Emparejar y ordenar al importar desde una planilla y desde Moodle XML. */
class MatchingAndOrderingImportTest {

    private static final String HEADER = "type,statement,matching_pairs,matching_distractors,ordering_items\n";

    @Test
    @DisplayName("Emparejar - una fila arma los dos lados, los pares y los distractores; la derecha va sin repetidos")
    void aRowBuildsAMatching() {
        final FileEntry entry = csv(HEADER + "MATCHING,Uní,HTTP -> Aplicación | TCP -> Transporte | UDP -> Transporte,"
                + "Física,\n");

        assertThat(entry.problems()).isEmpty();
        assertThat(entry.request().getType()).isEqualTo(ItemType.MATCHING);
        assertThat(entry.request().getPayload().toString()).isEqualTo(
                "{\"left\":[\"HTTP\",\"TCP\",\"UDP\"],\"right\":[\"Aplicación\",\"Transporte\",\"Física\"]}");
        assertThat(entry.request().getCriterion().path("pairs")).hasSize(3);
    }

    @Test
    @DisplayName("Emparejar - un par sin la flecha se rechaza en su columna en lugar de adivinar los lados")
    void aPairWithoutArrowIsRejected() {
        final FileEntry entry = csv(HEADER + "MATCHING,Uní,HTTP Aplicación,,\n");

        assertThat(entry.problems()).extracting(RowProblem::field, RowProblem::rule)
                .containsExactly(tuple(ItemRowMapper.MATCHING_PAIRS,
                        ItemRowMapper.MATCHING_PAIRS_INVALID));
    }

    @Test
    @DisplayName("Emparejar - un par con dos flechas se rechaza: la derecha no se podria volver a exportar")
    void aPairWithTwoArrowsIsRejected() {
        final FileEntry entry = csv(HEADER + "MATCHING,Uní,A -> B -> C,,\n");

        assertThat(entry.problems()).extracting(RowProblem::field, RowProblem::rule)
                .containsExactly(tuple(ItemRowMapper.MATCHING_PAIRS, ItemRowMapper.MATCHING_PAIRS_INVALID));
    }

    @Test
    @DisplayName("Ordenar - la celda trae el orden correcto, que es tambien la lista: el servicio la mezcla por alumno")
    void aRowBuildsAnOrdering() {
        final FileEntry entry = csv(HEADER + "ORDERING,Ordená,,,Análisis | Diseño | Prueba\n");

        assertThat(entry.problems()).isEmpty();
        assertThat(entry.request().getPayload().toString()).isEqualTo("{\"items\":[\"Análisis\",\"Diseño\",\"Prueba\"]}");
        assertThat(entry.request().getCriterion().toString()).isEqualTo("{\"order\":[\"Análisis\",\"Diseño\",\"Prueba\"]}");
    }

    @Test
    @DisplayName("Moodle XML - matching lee los pares y una subpregunta sin texto es un distractor")
    void moodleMatchingReadsPairsAndDistractors() {
        final FileEntry entry = xml("<question type=\"matching\"><name><text>Unir</text></name>"
                + "<questiontext format=\"plain_text\"><text>Uní</text></questiontext>"
                + subquestion("Francia", "París") + subquestion("Italia", "Roma") + subquestion("", "Lima")
                + "</question>");

        assertThat(entry.problems()).isEmpty();
        assertThat(entry.request().getPayload().toString())
                .isEqualTo("{\"left\":[\"Francia\",\"Italia\"],\"right\":[\"París\",\"Roma\",\"Lima\"]}");
    }

    @Test
    @DisplayName("Moodle XML - ordering de todo o nada se lee en el orden de su fraction, no el del archivo")
    void moodleAllOrNothingOrderingFollowsTheFraction() {
        final FileEntry entry = xml(ordering("ALL_OR_NOTHING", "ALL", "0",
                answer("2", "Diseño") + answer("1", "Análisis") + answer("3", "Prueba")));

        assertThat(entry.problems()).isEmpty();
        assertThat(entry.request().getType()).isEqualTo(ItemType.ORDERING);
        assertThat(entry.request().getCriterion().toString()).isEqualTo("{\"order\":[\"Análisis\",\"Diseño\",\"Prueba\"]}");
    }

    @Test
    @DisplayName("Moodle XML - un ordering con puntaje parcial o que ordena solo algunas respuestas se rechaza")
    void moodleOrderingThatGradesDifferentlyIsRejected() {
        final String answers = answer("1", "A") + answer("2", "B") + answer("3", "C");

        assertThat(xml(ordering("RELATIVE_NEXT_EXCLUDE_LAST", "ALL", "0", answers)).problems())
                .extracting(RowProblem::rule).containsExactly(MoodleQuestionMapper.PARTIAL_CREDIT);
        assertThat(xml(ordering("-1", "RANDOM", "2", answers)).problems())
                .extracting(RowProblem::rule).containsExactly(MoodleQuestionMapper.ORDERING_SUBSET);
        // Moodle exporta el tipo de correccion con su nombre, pero un archivo viejo puede traer el numero.
        assertThat(xml(ordering("-1", "0", "", answers)).problems()).isEmpty();
    }

    private static FileEntry csv(final String file) {
        final List<FileEntry> entries = new CsvItemFileReader().read(file.getBytes(StandardCharsets.UTF_8));
        assertThat(entries).hasSize(1);
        return entries.getFirst();
    }

    private static FileEntry xml(final String question) {
        final String file = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><quiz>" + question + "</quiz>";
        return new MoodleXmlItemFileReader().read(file.getBytes(StandardCharsets.UTF_8)).getFirst();
    }

    private static String subquestion(final String left, final String right) {
        return "<subquestion format=\"plain_text\"><text>" + left + "</text><answer><text>" + right
                + "</text></answer></subquestion>";
    }

    private static String ordering(final String grading, final String selectType, final String selectCount,
                                   final String answers) {
        return "<question type=\"ordering\"><name><text>Orden</text></name>"
                + "<questiontext format=\"plain_text\"><text>Ordená</text></questiontext>"
                + "<selecttype>" + selectType + "</selecttype><selectcount>" + selectCount + "</selectcount>"
                + "<gradingtype>" + grading + "</gradingtype>" + answers + "</question>";
    }

    private static String answer(final String fraction, final String text) {
        return "<answer fraction=\"" + fraction + "\" format=\"plain_text\"><text>" + text + "</text></answer>";
    }
}
