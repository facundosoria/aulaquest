package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Penalizaciones (2026-11-12): las penalizaciones de una pregunta abierta siguen las reglas de los criterios, salvo
 * que sus porcentajes suman hasta 100, y van con o sin criterios.
 */
class OpenAnswerPenaltiesValidationTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final JsonNode PAYLOAD = MAPPER.readTree("{\"instructions\":\"Explica\"}");

    private static final String CODE = "item.criterion.open_answer.";

    private static final String PENALTIES = "criterion.penalties";

    private final OpenAnswerPayloadValidator validator = new OpenAnswerPayloadValidator();

    private static ObjectNode entry(final String key, final Object weight) {
        final ObjectNode node = MAPPER.createObjectNode();
        node.put("key", key);
        node.put("name", "Nombre " + key);
        node.put("description", "Descripcion " + key);
        node.set("weight", MAPPER.valueToTree(weight));
        return node;
    }

    private static ObjectNode withPenalties(final JsonNode... penalties) {
        final ObjectNode root = MAPPER.createObjectNode();
        final ArrayNode array = root.putArray("penalties");
        for (final JsonNode one : penalties) {
            array.add(one);
        }
        return root;
    }

    private static void addCriteria(final ObjectNode root, final JsonNode... criteria) {
        final ArrayNode array = root.putArray("criteria");
        for (final JsonNode one : criteria) {
            array.add(one);
        }
    }

    private List<PayloadViolation> validate(final JsonNode criterion) {
        return validator.validate(PAYLOAD, criterion);
    }

    private static PayloadViolation violation(final String field, final String code) {
        return new PayloadViolation(field, CODE + code);
    }

    @Test
    @DisplayName("Penalizaciones - una sola del 60% con la rubrica de texto predefinida y sin criterios es valida")
    void onePenaltyWithAPredefinedTextRubric() {
        final ObjectNode criterion = withPenalties(entry("sin_ejemplo", 60));
        criterion.put("grading_instructions", "Evaluar la explicacion del concepto");
        criterion.set("rubric_ref", MAPPER.readTree("{\"id\":\"concept-explanation\",\"version\":1}"));

        assertThat(validate(criterion)).isEmpty();
    }

    @Test
    @DisplayName("Penalizaciones - dos de 30% junto a criterios con peso, con referencias a la biblioteca, son validas")
    void penaltiesWithWeightedCriteriaAndLibraryRefs() {
        final ObjectNode first = entry("sin_ejemplo", 30);
        first.set("saved_penalty_ref", MAPPER.readTree("{\"id\":\"3f2a1c4e-8b7d-4e6f-9a0b-1c2d3e4f5a6b\",\"version\":2}"));
        final ObjectNode criterion = withPenalties(first, entry("muy_largo", new java.math.BigDecimal("30.00")));
        criterion.set("saved_penalty_set_ref",
                MAPPER.readTree("{\"id\":\"4f2a1c4e-8b7d-4e6f-9a0b-1c2d3e4f5a6b\",\"version\":1}"));
        addCriteria(criterion, entry("concepto", 60), entry("ejemplo", 40));

        assertThat(validate(criterion)).isEmpty();
    }

    @Test
    @DisplayName("Penalizaciones - sumar exactamente 100 es valido; una lista vacia es como ninguna")
    void exactlyOneHundredAndEmptyAreValid() {
        assertThat(validate(withPenalties(entry("a", 33.33), entry("b", 33.33), entry("c", 33.34)))).isEmpty();
        assertThat(validate(withPenalties())).isEmpty();
    }

    @Test
    @DisplayName("Penalizaciones - si suman mas de 100, penalties_weights_sum en la lista")
    void moreThanOneHundredIsRejected() {
        assertThat(validate(withPenalties(entry("a", 60.01), entry("b", 40))))
                .containsExactly(violation(PENALTIES, "penalties_weights_sum"));
    }

    @Test
    @DisplayName("Penalizaciones - una clave igual a la de un criterio, o repetida, se rechaza con su ruta")
    void keysCannotRepeatNorMatchACriterion() {
        final ObjectNode criterion = withPenalties(entry("concepto", 10), entry("formato", 10), entry("formato", 10));
        addCriteria(criterion, entry("concepto", 100));

        assertThat(validate(criterion)).containsExactly(
                violation(PENALTIES + "[0].key", "penalties_key_matches_criterion"),
                violation(PENALTIES + "[2].key", "penalties_key_repeated"));
    }

    @Test
    @DisplayName("Penalizaciones / CI-69 - un peso de 0 o con 3 decimales se rechaza y la suma no se revisa")
    void invalidWeights() {
        assertThat(validate(withPenalties(entry("a", 0), entry("b", 33.333), entry("c", 90)))).containsExactly(
                violation(PENALTIES + "[0].weight", "penalties_weight_invalid"),
                violation(PENALTIES + "[1].weight", "penalties_weight_scale"));
    }

    @Test
    @DisplayName("Penalizaciones - nombre y descripcion obligatorios, con los codigos penalties_*")
    void requiredTexts() {
        final ObjectNode blank = entry("a", 10);
        blank.put("name", " ");
        blank.remove("description");

        assertThat(validate(withPenalties(blank))).containsExactly(
                violation(PENALTIES + "[0].name", "penalties_name_required"),
                violation(PENALTIES + "[0].description", "penalties_description_required"));
    }

    @Test
    @DisplayName("Penalizaciones - mas de 10, o algo que no es una lista, se rechaza en la lista")
    void countAndShape() {
        final JsonNode[] eleven = new JsonNode[11];
        for (int i = 0; i < eleven.length; i++) {
            eleven[i] = entry("p" + i, 1);
        }
        assertThat(validate(withPenalties(eleven))).containsExactly(violation(PENALTIES, "penalties_count"));

        final ObjectNode notAList = MAPPER.createObjectNode();
        notAList.put("penalties", "sin_ejemplo");
        assertThat(validate(notAList)).containsExactly(violation(PENALTIES, "penalties_must_be_array"));
    }

    @Test
    @DisplayName("Penalizaciones - sus textos suman al tope de 4000 con los criterios y la instruccion general")
    void sharedTextLimit() {
        final ObjectNode criterion = withPenalties(entry("a", 10));
        criterion.put("grading_instructions", "x".repeat(3990));

        assertThat(validate(criterion)).containsExactly(violation(PENALTIES, "penalties_text_too_long"));
    }

    @Test
    @DisplayName("Penalizaciones - una referencia a la biblioteca incompleta se rechaza con su ruta")
    void invalidLibraryRefs() {
        final ObjectNode first = entry("a", 10);
        first.set("saved_penalty_ref", MAPPER.readTree("{\"id\":\"no-es-uuid\",\"version\":1}"));
        final ObjectNode criterion = withPenalties(first);
        criterion.set("saved_penalty_set_ref", MAPPER.readTree("{\"id\":\"3f2a1c4e-8b7d-4e6f-9a0b-1c2d3e4f5a6b\"}"));

        assertThat(validate(criterion)).containsExactly(
                violation("criterion.saved_penalty_set_ref.version", "saved_penalty_set_ref_invalid"),
                violation(PENALTIES + "[0].saved_penalty_ref.id", "saved_penalty_ref_invalid"));
    }

    @Test
    @DisplayName("D19 - sin criterios, una instruccion general de 4000 no suma el tope conjunto de los criterios")
    void generalInstructionsAloneKeepTheirOwnLimit() {
        final ObjectNode criterion = MAPPER.createObjectNode();
        criterion.put("grading_instructions", "x".repeat(RubricCriteriaRules.MAX_GRADING_INSTRUCTIONS));

        assertThat(validate(criterion)).isEmpty();
    }
}
