package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.grading.ScoringRule;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.ScoringMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * HU78 (#7229) - Las reglas de armado del cuestionario del mago, una por una, sin base
 * ni HTTP. Los escenarios completos de la HU, por la API, son de #7231.
 */
class WizardQuizRulesTest {

    private static final String FOUR_OPTIONS = "{\"options\":[\"a\",\"b\",\"c\",\"d\"]}";
    private static final String SINGLE = "{\"correct_index\":2}";

    private final WizardQuizRules rules = new WizardQuizRules(JsonMapper.builder().build());

    @Test
    @DisplayName("HU78 CA1: una opcion multiple con 4 opciones, una correcta y sin penalizacion sirve")
    void aSingleAnswerMultipleChoiceWithFourOptionsIsAccepted() {
        assertDoesNotThrow(() -> rules.requireCompatible(List.of(1L, 2L), List.of(
                version(ItemType.MULTIPLE_CHOICE, FOUR_OPTIONS, SINGLE),
                version(ItemType.MULTIPLE_CHOICE, "{\"options\":[\"a\",\"b\",\"c\",\"d\",\"e\",\"f\"]}",
                        "{\"correct_index\":0,\"scoring\":{\"mode\":\"SINGLE\",\"floor\":0}}"))));
    }

    /**
     * El modo se lee exactamente como lo lee el corrector ({@code ScoringRule.modeOf}): una
     * pregunta sirve para el mago si y solo si el corrector la corrige con una sola correcta.
     * Desde HU7281 el modo se compara exacto, asi que {@code "single"} es un modo desconocido y el
     * corrector decide por las claves: sin pesos es SINGLE, con pesos es WEIGHTED.
     *
     * @param criterion  la clave de la pregunta
     * @param compatible si el corrector la corrige con una sola correcta
     */
    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(delimiter = '|', value = {
        "{\"correct_index\":0,\"scoring\":{\"mode\":\"SINGLE\"}} | true",
        "{\"correct_index\":0} | true",
        "{\"correct_index\":0,\"scoring\":{\"mode\":\"single\"}} | true",
        "{\"weights\":[100,0,0,0],\"scoring\":{\"mode\":\"single\"}} | false",
        "{\"weights\":[100,0,0,0]} | false"})
    @DisplayName("HU78 borde: el mago acepta una pregunta si y solo si el corrector la corrige como SINGLE")
    void theWizardReadsTheModeLikeTheCorrector(final String criterion, final boolean compatible) {
        final JsonNode parsed = JsonMapper.builder().build().readTree(criterion);
        assertEquals(compatible, ScoringRule.modeOf(parsed) == ScoringMode.SINGLE, "lectura del corrector");

        final List<ItemVersionEntity> versions = List.of(version(ItemType.MULTIPLE_CHOICE, FOUR_OPTIONS, criterion));
        if (compatible) {
            assertDoesNotThrow(() -> rules.requireCompatible(List.of(1L), versions));
        } else {
            assertRejected(versions.get(0), WizardQuizRules.SINGLE_CORRECT);
        }
    }

    /**
     * @param type cualquier tipo que no es opcion multiple, incluidas la calculada de opcion multiple
     *             y verdadero/falso
     */
    @ParameterizedTest(name = "{0}")
    @EnumSource(value = ItemType.class, names = "MULTIPLE_CHOICE", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("HU78 CA2: una pregunta que no es de opcion multiple se rechaza")
    void aQuestionThatIsNotMultipleChoiceIsRejected(final ItemType type) {
        assertRejected(version(type, FOUR_OPTIONS, SINGLE), WizardQuizRules.MULTIPLE_CHOICE_ONLY);
    }

    /**
     * @param payload un payload con menos de 4 opciones, o sin opciones
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"{\"options\":[\"a\",\"b\",\"c\"]}", "{\"options\":[\"a\",\"b\"]}", "{\"options\":[]}",
        "{}"})
    @DisplayName("HU78 CA3: una pregunta con menos de 4 opciones se rechaza")
    void aQuestionWithFewerThanFourOptionsIsRejected(final String payload) {
        assertRejected(version(ItemType.MULTIPLE_CHOICE, payload, SINGLE), WizardQuizRules.MIN_OPTIONS_KEY);
    }

    /**
     * @param criterion una clave que admite mas de una correcta o puntaje parcial
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "{\"weights\":[100,0,0,0]}",
        "{\"weights\":[50,50,0,0]}",
        "{\"correct_index\":0,\"correct_indexes\":[0,1],\"scoring\":{\"mode\":\"ALL_OR_NOTHING\"}}",
        "{\"correct_index\":0,\"correct_indexes\":[0,1],\"scoring\":{\"mode\":\"PARTIAL_WRONG_CANCELS\"}}",
        "{\"weights\":[100,0,0,0],\"scoring\":{\"mode\":\"WEIGHTED\"}}"})
    @DisplayName("HU78 CA3: una pregunta que no se corrige con una sola correcta (SINGLE) se rechaza")
    void aQuestionThatIsNotSingleIsRejected(final String criterion) {
        assertRejected(version(ItemType.MULTIPLE_CHOICE, FOUR_OPTIONS, criterion), WizardQuizRules.SINGLE_CORRECT);
    }

    @Test
    @DisplayName("HU78 CA3: una pregunta con penalizacion se rechaza")
    void aQuestionWithPenaltyIsRejected() {
        assertRejected(version(ItemType.MULTIPLE_CHOICE, FOUR_OPTIONS,
                "{\"correct_index\":1,\"scoring\":{\"mode\":\"SINGLE\",\"floor\":-100}}"),
                WizardQuizRules.PENALTY_NOT_ALLOWED);
    }

    @Test
    @DisplayName("HU78: se informa la primera pregunta que falla, con su posicion y su id")
    void onlyTheFirstFailingQuestionIsReported() {
        final ResponseStatusException rejected = assertThrows(ResponseStatusException.class,
                () -> rules.requireCompatible(List.of(10L, 20L, 30L), List.of(
                        version(ItemType.MULTIPLE_CHOICE, FOUR_OPTIONS, SINGLE),
                        version(ItemType.TRUE_FALSE, "{}", "{\"correct\":true}"),
                        version(ItemType.MULTIPLE_CHOICE, "{\"options\":[\"a\"]}", SINGLE))));

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, rejected.getStatusCode());
        assertEquals("items[1]: content.wizard.multiple_choice_only; item_version_id: 20", rejected.getReason());
    }

    @Test
    @DisplayName("HU78: de una pregunta que rompe varias reglas se informa la primera")
    void onlyTheFirstBrokenRuleOfAQuestionIsReported() {
        final ResponseStatusException rejected = assertThrows(ResponseStatusException.class,
                () -> rules.requireCompatible(List.of(7L), List.of(version(ItemType.MULTIPLE_CHOICE,
                        "{\"options\":[\"a\",\"b\"]}", "{\"weights\":[50,50],\"scoring\":{\"floor\":-100}}"))));

        assertEquals("items[0]: content.wizard.min_options; item_version_id: 7", rejected.getReason());
    }

    /**
     * @param key  la clave de la regla que viaja dentro del {@code message}
     * @param code el codigo estable (issue #93) que le corresponde
     */
    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
        "content.wizard.multiple_choice_only, THEORY_CONTENT_WIZARD_MULTIPLE_CHOICE_ONLY",
        "content.wizard.min_options, THEORY_CONTENT_WIZARD_MIN_OPTIONS",
        "content.wizard.single_correct, THEORY_CONTENT_WIZARD_SINGLE_CORRECT",
        "content.wizard.penalty_not_allowed, THEORY_CONTENT_WIZARD_PENALTY_NOT_ALLOWED"})
    @DisplayName("HU107-CA1 · HU78: cada regla del mago tiene su codigo estable THEORY_CONTENT_WIZARD_*")
    void eachWizardRuleMapsToItsStableCode(final String key, final TheoryErrorCode code) {
        assertThat(WizardQuizRules.codeOf(key)).isEqualTo(code);
    }

    @Test
    @DisplayName("HU107-CA1 · HU78: una regla desconocida no tiene codigo y se informa con su clave")
    void anUnknownRuleHasNoCode() {
        assertThatThrownBy(() -> WizardQuizRules.codeOf("content.wizard.inventada"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("regla del mago desconocida: content.wizard.inventada");
    }

    @Test
    @DisplayName("HU107-CA1 · HU78: solo la regla de opciones minimas lleva dato variable (min = 4)")
    void onlyTheMinOptionsRuleCarriesAParam() {
        assertThat(WizardQuizRules.paramsOf(WizardQuizRules.MIN_OPTIONS_KEY)).isEqualTo(Map.of("min", 4));
        assertThat(WizardQuizRules.paramsOf(WizardQuizRules.SINGLE_CORRECT)).isEmpty();
        assertThat(WizardQuizRules.paramsOf(WizardQuizRules.PENALTY_NOT_ALLOWED)).isEmpty();
        assertThat(WizardQuizRules.paramsOf(WizardQuizRules.MULTIPLE_CHOICE_ONLY)).isEmpty();
    }

    private void assertRejected(final ItemVersionEntity version, final String key) {
        final ResponseStatusException rejected = assertThrows(ResponseStatusException.class,
                () -> rules.requireCompatible(List.of(42L), List.of(version)));

        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, rejected.getStatusCode());
        assertEquals("items[0]: " + key + "; item_version_id: 42", rejected.getReason());
    }

    private static ItemVersionEntity version(final ItemType type, final String payload, final String criterion) {
        final ItemVersionEntity version = new ItemVersionEntity();
        version.setType(type);
        version.setPayload(payload);
        version.setCriterion(criterion);
        return version;
    }
}
