package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.EditClassification;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.ItemVersionView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** HU48 #4827 (CI-67): la clasificacion sale del diff entre la version nueva y la anterior. */
class ItemEditClassifierTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /** Limite de la HU para la clasificacion, en milisegundos. */
    private static final long P95_LIMIT_MS = 200;

    private final ItemEditClassifier classifier = new ItemEditClassifier();

    private static ItemVersionView multipleChoice(final String statement, final String options, final int correct) {
        return new ItemVersionView(ItemType.MULTIPLE_CHOICE, statement,
                MAPPER.readTree("{\"options\":" + options + ",\"option_ids\":[\"a\",\"b\",\"c\"]}"),
                MAPPER.readTree("{\"correct_index\":" + correct + "}"));
    }

    @Test
    @DisplayName("HU48 CA1 y escenario 1 (CI-67): corregir una falta de ortografia del enunciado es una errata")
    void ca1FixingTheStatementIsAnErratum() {
        final ItemVersionView before = multipleChoice("Que lenguaje compila a bytcode?", "[\"Java\",\"Go\",\"C\"]", 0);
        final ItemVersionView after = multipleChoice("Que lenguaje compila a bytecode?", "[\"Java\",\"Go\",\"C\"]", 0);

        assertThat(classifier.classify(before, after)).isEqualTo(EditClassification.ERRATUM);
    }

    @Test
    @DisplayName("HU48 (CI-67): corregir el texto de una opcion que conserva su id es una errata")
    void fixingAnOptionTextIsAnErratum() {
        final ItemVersionView before = multipleChoice("Enunciado", "[\"Jaba\",\"Go\",\"C\"]", 0);
        final ItemVersionView after = multipleChoice("Enunciado", "[\"Java\",\"Go\",\"C\"]", 0);

        assertThat(classifier.classify(before, after)).isEqualTo(EditClassification.ERRATUM);
    }

    @Test
    @DisplayName("HU48 CA2 y escenario 2 (CI-67): marcar otra opcion como correcta es un recalculo")
    void ca2ChangingTheCorrectOptionRecalculates() {
        final ItemVersionView before = multipleChoice("Enunciado", "[\"Java\",\"Go\",\"C\"]", 1);
        final ItemVersionView after = multipleChoice("Enunciado", "[\"Java\",\"Go\",\"C\"]", 0);

        assertThat(classifier.classify(before, after)).isEqualTo(EditClassification.RECALCULATION);
    }

    @Test
    @DisplayName("HU48 (CI-67): reordenar las opciones recalcula, porque la respuesta del alumno es por posicion")
    void reorderingOptionsRecalculatesBecauseAnswersArePositional() {
        final ItemVersionView before = new ItemVersionView(ItemType.MULTIPLE_CHOICE, "Enunciado",
                MAPPER.readTree("{\"options\":[\"Java\",\"Go\"],\"option_ids\":[\"a\",\"b\"]}"),
                MAPPER.readTree("{\"correct_index\":0}"));
        final ItemVersionView after = new ItemVersionView(ItemType.MULTIPLE_CHOICE, "Enunciado",
                MAPPER.readTree("{\"options\":[\"Go\",\"Java\"],\"option_ids\":[\"b\",\"a\"]}"),
                MAPPER.readTree("{\"correct_index\":1}"));

        // La correcta sigue siendo la opcion a, pero el orden visible es parte de la clave canonica:
        // una respuesta guardada como "posicion 0" ahora seria otra opcion.
        assertThat(classifier.classify(before, after)).isEqualTo(EditClassification.RECALCULATION);
    }

    @Test
    @DisplayName("HU48 (CI-67): guardar sin cambios no recalcula")
    void savingWithoutChangesIsNotARecalculation() {
        final ItemVersionView version = multipleChoice("Enunciado", "[\"Java\",\"Go\",\"C\"]", 0);

        assertThat(classifier.classify(version, version)).isEqualTo(EditClassification.ERRATUM);
    }

    @Test
    @DisplayName("HU48 (CI-67): un campo de la clave que el diff no conoce cuenta como recalculo")
    void anUnknownCriterionFieldRecalculates() {
        final ItemVersionView before = multipleChoice("Enunciado", "[\"Java\",\"Go\",\"C\"]", 0);
        final ItemVersionView after = new ItemVersionView(ItemType.MULTIPLE_CHOICE, "Enunciado",
                before.payload(), MAPPER.readTree("{\"correct_index\":0,\"bonus\":10}"));

        assertThat(classifier.classify(before, after)).isEqualTo(EditClassification.RECALCULATION);
    }

    @Test
    @DisplayName("D24 T-R1 (CI-67): cambiar un peso, un criterio o la instruccion general de una abierta recalcula")
    void changingTheCriteriaOfAnOpenAnswerRecalculates() {
        final String criteria = "\"criteria\":[{\"key\":\"concepto\",\"name\":\"Concepto\",\"description\":\"Explica\","
                + "\"weight\":%s},{\"key\":\"ejemplo\",\"name\":\"Ejemplo\",\"description\":\"Da uno\",\"weight\":%s}]";
        final ItemVersionView before = openAnswer("{" + criteria.formatted(60, 40) + "}");

        assertThat(classifier.classify(before, openAnswer("{" + criteria.formatted(50, 50) + "}")))
                .isEqualTo(EditClassification.RECALCULATION);
        assertThat(classifier.classify(before, openAnswer("{" + criteria.formatted(60, 40).replace("Explica", "Define")
                + "}"))).isEqualTo(EditClassification.RECALCULATION);
        assertThat(classifier.classify(before, openAnswer("{\"grading_instructions\":\"No penalizar la ortografia\","
                + criteria.formatted(60, 40) + "}"))).isEqualTo(EditClassification.RECALCULATION);
        assertThat(classifier.classify(before, openAnswer("{" + criteria.formatted(60, 40) + "}")))
                .isEqualTo(EditClassification.ERRATUM);
    }

    private static ItemVersionView openAnswer(final String criterion) {
        return new ItemVersionView(ItemType.OPEN_ANSWER, "Explica la inversion de dependencias",
                MAPPER.readTree("{\"instructions\":\"Con un ejemplo\"}"), MAPPER.readTree(criterion));
    }

    @Test
    @DisplayName("HU48 performance: clasificar dos versiones con 50 opciones tiene p95 < 200 ms")
    void classificationP95StaysUnderTheLimit() {
        final ItemVersionView before = wide("Enunciado", 0);
        final ItemVersionView after = wide("Enunciado corregido", 0);
        final List<Long> elapsed = new ArrayList<>();
        for (int run = 0; run < 200; run++) {
            final long start = System.nanoTime();
            classifier.classify(before, after);
            elapsed.add((System.nanoTime() - start) / 1_000_000);
        }
        Collections.sort(elapsed);

        assertThat(elapsed.get((int) Math.ceil(elapsed.size() * 0.95) - 1)).isLessThan(P95_LIMIT_MS);
    }

    private static ItemVersionView wide(final String statement, final int correct) {
        final StringBuilder options = new StringBuilder("[");
        final StringBuilder weights = new StringBuilder("[");
        for (int index = 0; index < 50; index++) {
            options.append(index == 0 ? "" : ",").append("\"opcion ").append(index).append('"');
            weights.append(index == 0 ? "" : ",").append(index == correct ? 100 : 0);
        }
        return new ItemVersionView(ItemType.MULTIPLE_CHOICE, statement,
                MAPPER.readTree("{\"options\":" + options + "]}"),
                MAPPER.readTree("{\"weights\":" + weights + "]}"));
    }
}
