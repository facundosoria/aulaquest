package ar.edu.utn.frc.tup.p4.grading;

import ar.edu.utn.frc.tup.p4.grading.impl.MatchingCorrector;
import ar.edu.utn.frc.tup.p4.grading.impl.MultipleChoiceCorrector;
import ar.edu.utn.frc.tup.p4.grading.impl.OrderingCorrector;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU52 (CI-68) - La respuesta dada sobre la version vista, llevada a la vigente por el id de
 * cada opcion (HU48, FIX-5). Cada caso corrige con el corrector real, para probar la nota y no
 * solo la forma del JSON.
 */
class SeenResponseTranslatorTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final MultipleChoiceCorrector MULTIPLE_CHOICE = new MultipleChoiceCorrector();

    private static final OrderingCorrector ORDERING = new OrderingCorrector();

    private static final MatchingCorrector MATCHING = new MatchingCorrector();

    private static JsonNode json(final String text) {
        return MAPPER.readTree(text);
    }

    private static JsonNode translate(final ItemType type, final String seen, final String current,
                                      final String response) {
        return SeenResponseTranslator.toCurrent(type, json(seen), json(current), json(response));
    }

    @Test
    @DisplayName("HU52-CA1 (CI-68) - opcion multiple reordenada: la opcion que marco el alumno se busca por su id")
    void multipleChoiceFollowsTheOptionIdWhenTheOptionsAreReordered() {
        final JsonNode translated = translate(ItemType.MULTIPLE_CHOICE, "{\"options\":[\"A\",\"B\",\"C\"]}",
                "{\"options\":[\"C\",\"A\",\"B\"],\"option_ids\":[\"c\",\"a\",\"b\"]}", "{\"selected_index\":1}");

        assertThat(translated.path("selected_index").asInt()).isEqualTo(2);
        assertThat(MULTIPLE_CHOICE.score(json("{\"correct_index\":2}"), translated)).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("HU52 (CI-68) - varias marcas: se traducen todas")
    void multipleChoiceTranslatesEveryMark() {
        final JsonNode translated = translate(ItemType.MULTIPLE_CHOICE, "{\"options\":[\"A\",\"B\",\"C\"]}",
                "{\"options\":[\"C\",\"B\",\"A\"],\"option_ids\":[\"c\",\"b\",\"a\"]}", "{\"selected_indexes\":[0,2]}");

        assertThat(translated.path("selected_indexes")).isEqualTo(json("[2,0]"));
    }

    @Test
    @DisplayName("HU52 (CI-68, R3) - una opcion retirada se descarta: no suma ni penaliza")
    void aRetiredOptionIsDropped() {
        final String seen = "{\"options\":[\"A\",\"B\",\"C\"]}";
        final String current = "{\"options\":[\"A\",\"C\"],\"option_ids\":[\"a\",\"c\"]}";

        assertThat(translate(ItemType.MULTIPLE_CHOICE, seen, current, "{\"selected_index\":1}").has("selected_index"))
                .isFalse();
        assertThat(translate(ItemType.MULTIPLE_CHOICE, seen, current, "{\"selected_indexes\":[0,1]}")
                .path("selected_indexes")).isEqualTo(json("[0]"));
    }

    @Test
    @DisplayName("HU52 (CI-68, R2) - un indice que la version vista no tenia no acierta la opcion que agrega la vigente")
    void anOutOfRangeIndexStaysWrongWhenTheCurrentVersionAddsThatPosition() {
        final JsonNode translated = translate(ItemType.MULTIPLE_CHOICE, "{\"options\":[\"A\",\"B\"]}",
                "{\"options\":[\"A\",\"B\",\"C\"],\"option_ids\":[\"a\",\"b\",\"n1\"]}", "{\"selected_index\":2}");

        assertThat(MULTIPLE_CHOICE.score(json("{\"correct_index\":2}"), translated)).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("HU52 escenario 3 (R5) - un entero fuera del rango de int se sigue ignorando, como antes de la errata")
    void anIntegerBeyondIntIsLeftForTheCorrectorToIgnore() {
        final String seen = "{\"options\":[\"A\",\"B\"]}";
        final String erratum = "{\"options\":[\"A corregida\",\"B\"],\"option_ids\":[\"a\",\"b\"]}";
        final JsonNode criterion = json("{\"correct_index\":0}");
        final String many = "{\"selected_indexes\":[0,2147483648]}";

        assertThat(MULTIPLE_CHOICE.score(criterion, translate(ItemType.MULTIPLE_CHOICE, seen, erratum, many)))
                .isEqualByComparingTo(MULTIPLE_CHOICE.score(criterion, json(many)))
                .isEqualByComparingTo(BigDecimal.ONE);
        assertThat(translate(ItemType.MULTIPLE_CHOICE, seen, erratum, "{\"selected_index\":2147483648}"))
                .isEqualTo(json("{\"selected_index\":2147483648}"));
    }

    @Test
    @DisplayName("HU52 escenario 3 (CI-68) - errata en el texto de un elemento de ordenar: la misma nota")
    void anOrderingErratumKeepsTheGrade() {
        final JsonNode translated = translate(ItemType.ORDERING, "{\"items\":[\"x\",\"y\",\"z\"]}",
                "{\"items\":[\"x corregido\",\"y\",\"z\"],\"item_ids\":[\"a\",\"b\",\"c\"]}", "{\"order\":[\"x\",\"y\",\"z\"]}");

        assertThat(ORDERING.score(json("{\"order\":[\"x corregido\",\"y\",\"z\"]}"), translated))
                .isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("HU52 (CI-68, R3) - ordenar con un elemento retirado compara el orden de los que siguen")
    void orderingComparesTheSurvivingElements() {
        final JsonNode translated = translate(ItemType.ORDERING, "{\"items\":[\"A\",\"B\",\"C\"]}",
                "{\"items\":[\"A\",\"B\"],\"item_ids\":[\"a\",\"b\"]}", "{\"order\":[\"A\",\"C\",\"B\"]}");

        assertThat(translated.path("order")).isEqualTo(json("[\"A\",\"B\"]"));
        assertThat(ORDERING.score(json("{\"order\":[\"A\",\"B\"]}"), translated)).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("HU52 (CI-68, R2) - ordenar con un texto que la version vista no tenia no acierta aunque la vigente lo agregue")
    void orderingWithAnUnknownTextStaysWrong() {
        final JsonNode translated = translate(ItemType.ORDERING, "{\"items\":[\"A\",\"B\"]}",
                "{\"items\":[\"A\",\"B\",\"D\"],\"item_ids\":[\"a\",\"b\",\"n1\"]}", "{\"order\":[\"A\",\"B\",\"D\"]}");

        assertThat(ORDERING.score(json("{\"order\":[\"A\",\"B\",\"D\"]}"), translated)).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("HU52 escenario 3 (CI-68) - errata en emparejar: los pares se llevan a los textos vigentes y la nota no cambia")
    void aMatchingErratumKeepsTheGrade() {
        final JsonNode translated = translate(ItemType.MATCHING, "{\"left\":[\"1\",\"2\"],\"right\":[\"a\",\"b\"]}",
                "{\"left\":[\"uno\",\"2\"],\"right\":[\"b\",\"a\"],\"left_ids\":[\"a\",\"b\"],\"right_ids\":[\"b\",\"a\"]}",
                "{\"pairs\":[{\"left\":\"1\",\"right\":\"a\"},{\"left\":\"2\",\"right\":\"b\"}]}");

        assertThat(MATCHING.score(json("{\"pairs\":[{\"left\":\"uno\",\"right\":\"a\"},{\"left\":\"2\",\"right\":\"b\"}]}"),
                translated)).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    @DisplayName("HU52 (CI-68, R2) - emparejar: un texto desconocido no acierta y no deja contar un segundo par del mismo lado")
    void matchingKeepsTheFirstPairOfEachLeftAndDropsUnknownTexts() {
        final String seen = "{\"left\":[\"1\",\"2\"],\"right\":[\"a\",\"b\"]}";
        final String current = "{\"left\":[\"1\",\"2\"],\"right\":[\"a\",\"b\",\"e\"],"
                + "\"left_ids\":[\"a\",\"b\"],\"right_ids\":[\"a\",\"b\",\"n1\"]}";
        final JsonNode criterion = json("{\"pairs\":[{\"left\":\"1\",\"right\":\"e\"},{\"left\":\"2\",\"right\":\"b\"}]}");

        final JsonNode unknown = translate(ItemType.MATCHING, seen, current,
                "{\"pairs\":[{\"left\":\"1\",\"right\":\"e\"},{\"left\":\"2\",\"right\":\"b\"}]}");
        final JsonNode duplicated = translate(ItemType.MATCHING, seen, current,
                "{\"pairs\":[{\"left\":\"2\",\"right\":\"zzz\"},{\"left\":\"2\",\"right\":\"b\"}]}");

        assertThat(MATCHING.score(criterion, unknown)).isEqualByComparingTo("0.5");
        assertThat(MATCHING.score(criterion, duplicated)).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("HU52 (CI-68) - sin ids de opcion, la clave vigente solo si lo que vio el alumno no cambio, salvo interaction")
    void withoutOptionIdsTheAnswerCarriesOverOnlyIfWhatTheStudentSawIsTheSame() {
        final JsonNode seen = json("{\"text\":\"Compila a ___\",\"gaps\":[{\"options\":[\"Java\",\"Go\"]}]}");

        assertThat(SeenResponseTranslator.carriesOver(ItemType.MISSING_WORD, seen,
                json("{\"text\":\"Compila a ___\",\"interaction\":\"drag\",\"gaps\":[{\"options\":[\"Java\",\"Go\"]}]}")))
                .as("arrastrar es solo presentacion").isTrue();
        assertThat(SeenResponseTranslator.carriesOver(ItemType.MISSING_WORD, seen,
                json("{\"text\":\"Compila a ___\",\"gaps\":[{\"options\":[\"Go\",\"Java\"]}]}")))
                .as("reordenar las opciones").isFalse();
        assertThat(SeenResponseTranslator.carriesOver(ItemType.MISSING_WORD, seen,
                json("{\"text\":\"Se compila a ___\",\"gaps\":[{\"options\":[\"Java\",\"Go\"]}]}")))
                .as("el texto da sentido al hueco: ante la duda, la version vista").isFalse();
        assertThat(SeenResponseTranslator.carriesOver(ItemType.MULTIPLE_CHOICE, json("{\"options\":[\"A\",\"B\"]}"),
                json("{\"options\":[\"B\",\"A\"],\"option_ids\":[\"b\",\"a\"]}")))
                .as("con ids siempre se traduce").isTrue();
    }

    @Test
    @DisplayName("HU52 (CI-68) - verdadero/falso, respuesta corta y numerica: la respuesta es un valor y la clave vigente siempre se aplica")
    void selfContainedAnswersAlwaysCarryOver() {
        for (final ItemType type : new ItemType[] {ItemType.TRUE_FALSE, ItemType.SHORT_ANSWER, ItemType.NUMERIC}) {
            assertThat(SeenResponseTranslator.carriesOver(type, json("{}"), json("{\"hint\":\"Considere la JVM\"}")))
                    .as(type.name()).isTrue();
        }
    }

    @Test
    @DisplayName("HU52 (CI-68) - cloze: reordenar las preguntas del texto no aplica la clave vigente; arrastrar dentro de un hueco si")
    void aClozeCarriesOverOnlyIfItsTextAndBlanksAreTheSame() {
        final JsonNode seen = json("{\"text\":\"Java compila a bytecode {1} Go compila a bytecode {2}\","
                + "\"blanks\":[{\"payload\":{}},{\"payload\":{\"text\":\"___\",\"gaps\":[{\"options\":[\"a\",\"b\"]}]}}]}");

        assertThat(SeenResponseTranslator.carriesOver(ItemType.CLOZE, seen,
                json("{\"text\":\"Go compila a bytecode {1} Java compila a bytecode {2}\","
                        + "\"blanks\":[{\"payload\":{}},{\"payload\":{\"text\":\"___\",\"gaps\":[{\"options\":[\"a\",\"b\"]}]}}]}")))
                .as("el hueco 1 ya no es la misma pregunta").isFalse();
        assertThat(SeenResponseTranslator.carriesOver(ItemType.CLOZE, seen,
                json("{\"text\":\"Java compila a bytecode {1} Go compila a bytecode {2}\",\"blanks\":[{\"payload\":{}},"
                        + "{\"payload\":{\"text\":\"___\",\"interaction\":\"drag\",\"gaps\":[{\"options\":[\"a\",\"b\"]}]}}]}")))
                .as("arrastrar dentro del hueco").isTrue();
        assertThat(seen.path("blanks").get(1).path("payload").has("text")).as("el payload no se modifica").isTrue();
    }

    @Test
    @DisplayName("HU52 (CI-68) - un tipo sin opciones con id no se traduce, y la respuesta original nunca se modifica")
    void typesWithoutOptionIdsAreLeftAloneAndTheOriginalIsUntouched() {
        final JsonNode trueFalse = json("{\"value\":true}");
        final JsonNode original = json("{\"selected_index\":0}");
        final JsonNode before = original.deepCopy();

        assertThat(SeenResponseTranslator.toCurrent(ItemType.TRUE_FALSE, json("{}"), json("{}"), trueFalse))
                .isSameAs(trueFalse);
        SeenResponseTranslator.toCurrent(ItemType.MULTIPLE_CHOICE, json("{\"options\":[\"A\",\"B\"]}"),
                json("{\"options\":[\"B\",\"A\"],\"option_ids\":[\"b\",\"a\"]}"), original);
        assertThat(original).isEqualTo(before);
    }
}
