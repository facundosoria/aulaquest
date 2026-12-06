package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * D24 (T-R1, registro tpi-llm 2026-10-31): los criterios de la rubrica de una pregunta abierta siguen las mismas
 * reglas que el Tema 07, cada error con su ruta.
 */
class OpenAnswerCriteriaValidationTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final JsonNode PAYLOAD = MAPPER.readTree("{\"instructions\":\"Explica\"}");

    private static final String CODE = "item.criterion.open_answer.";

    private final OpenAnswerPayloadValidator validator = new OpenAnswerPayloadValidator();

    private static JsonNode json(final String raw) {
        return MAPPER.readTree(raw);
    }

    private static ObjectNode criterion(final String key, final String name, final String description,
                                        final Object weight) {
        final ObjectNode node = MAPPER.createObjectNode();
        node.put("key", key);
        node.put("name", name);
        node.put("description", description);
        node.set("weight", MAPPER.valueToTree(weight));
        return node;
    }

    private static JsonNode withCriteria(final JsonNode... criteria) {
        final ObjectNode root = MAPPER.createObjectNode();
        final ArrayNode array = root.putArray("criteria");
        for (final JsonNode one : criteria) {
            array.add(one);
        }
        return root;
    }

    private static JsonNode twoCriteria() {
        return withCriteria(criterion("concepto", "Concepto", "Explica que es", 60),
                criterion("ejemplo", "Ejemplo", "Da un ejemplo", 40));
    }

    private List<PayloadViolation> validate(final JsonNode criterion) {
        return validator.validate(PAYLOAD, criterion);
    }

    private static List<PayloadViolation> only(final String field, final String code) {
        return List.of(new PayloadViolation(field, CODE + code));
    }

    @Test
    @DisplayName("D24 T-R1 - Con criterios validos, grading_instructions y saved_rubric_ref es valida")
    void validCriteriaWithGeneralInstructionsAndSavedRubricRef() {
        final ObjectNode criterion = (ObjectNode) twoCriteria();
        criterion.put("grading_instructions", "No penalizar la ortografia");
        criterion.set("rubric_ref", json("{\"id\":\"concept-explanation\",\"version\":1}"));
        criterion.set("saved_rubric_ref", json("{\"id\":\"3f2a1c4e-8b7d-4e6f-9a0b-1c2d3e4f5a6b\",\"version\":3}"));

        assertTrue(validate(criterion).isEmpty());
    }

    @Test
    @DisplayName("D24 T-R1 - Pesos con decimales que suman 100 en decimal exacto son validos (33.3 + 33.3 + 33.4)")
    void decimalWeightsThatAddUpToExactly100AreValid() {
        assertTrue(validate(json("{\"criteria\":["
                + "{\"key\":\"a\",\"name\":\"A\",\"description\":\"a\",\"weight\":33.3},"
                + "{\"key\":\"b\",\"name\":\"B\",\"description\":\"b\",\"weight\":33.3},"
                + "{\"key\":\"c\",\"name\":\"C\",\"description\":\"c\",\"weight\":33.4}]}")).isEmpty());
        assertTrue(validate(json("{\"criteria\":["
                + "{\"key\":\"a\",\"name\":\"A\",\"description\":\"a\",\"weight\":0.1},"
                + "{\"key\":\"b\",\"name\":\"B\",\"description\":\"b\",\"weight\":99.9}]}")).isEmpty());
    }

    @Test
    @DisplayName("D24 CI-69 - Pesos con hasta 2 decimales son validos; los ceros de mas no cuentan (33.33, 50.10)")
    void weightsWithUpToTwoDecimalsAreValidCi69() {
        assertTrue(validate(json("{\"criteria\":["
                + "{\"key\":\"a\",\"name\":\"A\",\"description\":\"a\",\"weight\":33.33},"
                + "{\"key\":\"b\",\"name\":\"B\",\"description\":\"b\",\"weight\":33.33},"
                + "{\"key\":\"c\",\"name\":\"C\",\"description\":\"c\",\"weight\":33.34}]}")).isEmpty());
        assertTrue(validate(json("{\"criteria\":["
                + "{\"key\":\"a\",\"name\":\"A\",\"description\":\"a\",\"weight\":50.10},"
                + "{\"key\":\"b\",\"name\":\"B\",\"description\":\"b\",\"weight\":49.900}]}")).isEmpty());
    }

    @Test
    @DisplayName("D24 CI-69 - Un peso con 3 decimales se rechaza en su criterio y no se informa ademas la suma")
    void weightsWithThreeDecimalsAreRejectedWithoutTheSumCi69() {
        assertEquals(List.of(
                        new PayloadViolation("criterion.criteria[0].weight", CODE + "criteria_weight_scale"),
                        new PayloadViolation("criterion.criteria[1].weight", CODE + "criteria_weight_scale"),
                        new PayloadViolation("criterion.criteria[2].weight", CODE + "criteria_weight_scale")),
                validate(json("{\"criteria\":["
                        + "{\"key\":\"a\",\"name\":\"A\",\"description\":\"a\",\"weight\":33.333},"
                        + "{\"key\":\"b\",\"name\":\"B\",\"description\":\"b\",\"weight\":33.333},"
                        + "{\"key\":\"c\",\"name\":\"C\",\"description\":\"c\",\"weight\":33.334}]}")));
    }

    @Test
    @DisplayName("D24 T-R1 - Un unico criterio de peso 100 y diez criterios de peso 10 son validos")
    void oneAndTenCriteriaAreValid() {
        assertTrue(validate(withCriteria(criterion("todo", "Todo", "Todo", 100))).isEmpty());
        final JsonNode[] ten = new JsonNode[RubricCriteriaRules.MAX_CRITERIA];
        for (int i = 0; i < ten.length; i++) {
            ten[i] = criterion("c_" + i, "Criterio " + i, "Evalua " + i, 10);
        }
        assertTrue(validate(withCriteria(ten)).isEmpty());
    }

    @Test
    @DisplayName("D24 T-R1 - Los topes se cuentan en code points: un emoji en el nombre cuenta como 1")
    void anEmojiCountsAsOneCodePoint() {
        // 99 letras y un emoji: 100 code points, 101 unidades UTF-16.
        final String name = "a".repeat(99) + "😀";
        assertEquals(101, name.length());
        assertTrue(validate(withCriteria(criterion("concepto", name, "d", 100))).isEmpty());

        assertEquals(only("criterion.criteria[0].name", "criteria_name_too_long"),
                validate(withCriteria(criterion("concepto", name + "b", "d", 100))));
    }

    @Test
    @DisplayName("D24 T-R1 - La clave acepta minusculas con tilde, digitos y _")
    void theKeyAcceptsLowercaseLettersDigitsAndUnderscore() {
        assertTrue(validate(withCriteria(criterion("explicación_2", "N", "D", 100))).isEmpty());
        assertTrue(validate(withCriteria(criterion("k".repeat(40), "N", "D", 100))).isEmpty());
    }

    @Test
    @DisplayName("D24 T-R1 - Sin criteria o con criteria en null la pregunta se valida igual que antes")
    void withoutCriteriaNothingChanges() {
        assertTrue(validate(json("{\"grading_instructions\":\"Evalua la claridad\"}")).isEmpty());
        assertTrue(validate(json("{\"criteria\":null}")).isEmpty());
        assertTrue(validate(json("{\"saved_rubric_ref\":null}")).isEmpty());
    }

    @Test
    @DisplayName("D24 T-R1 - criteria que no es lista se rechaza en criterion.criteria")
    void criteriaMustBeAnArray() {
        assertEquals(only("criterion.criteria", "criteria_must_be_array"), validate(json("{\"criteria\":\"Concepto\"}")));
        assertEquals(only("criterion.criteria", "criteria_must_be_array"), validate(json("{\"criteria\":{}}")));
    }

    @Test
    @DisplayName("D24 T-R4 - Una lista vacia es una pregunta sin criterios, como la rubrica de solo texto de la biblioteca")
    void anEmptyListIsNoCriteria() {
        assertTrue(validate(json("{\"criteria\":[]}")).isEmpty());
        assertTrue(validate(json("{\"grading_instructions\":\"Explica con un ejemplo\",\"criteria\":[],"
                + "\"saved_rubric_ref\":{\"id\":\"3f2a1c4e-8b7d-4e6f-9a0b-1c2d3e4f5a6b\",\"version\":1}}")).isEmpty());
    }

    @Test
    @DisplayName("D24 T-R1 - Una lista de mas de 10 criterios se rechaza en criterion.criteria")
    void criteriaCountIsAtMostTen() {
        final JsonNode[] eleven = new JsonNode[RubricCriteriaRules.MAX_CRITERIA + 1];
        for (int i = 0; i < eleven.length; i++) {
            eleven[i] = criterion("c_" + i, "C", "D", 1);
        }
        assertEquals(only("criterion.criteria", "criteria_count"), validate(withCriteria(eleven)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Concepto", "con espacio", "con-guion", "", "kkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkk"})
    @DisplayName("D24 T-R1 - Una clave fuera de la regla se rechaza en criterion.criteria[1].key")
    void anInvalidKeyIsRejected(final String key) {
        assertEquals(only("criterion.criteria[1].key", "criteria_key_invalid"),
                validate(withCriteria(criterion("concepto", "N", "D", 60), criterion(key, "N", "D", 40))));
    }

    @Test
    @DisplayName("D24 T-R1 - Una clave ausente o que no es texto se rechaza")
    void aMissingKeyIsRejected() {
        final ObjectNode noKey = criterion("x", "N", "D", 100);
        noKey.remove("key");
        assertEquals(only("criterion.criteria[0].key", "criteria_key_invalid"), validate(withCriteria(noKey)));
        noKey.put("key", 5);
        assertEquals(only("criterion.criteria[0].key", "criteria_key_invalid"), validate(withCriteria(noKey)));
    }

    @Test
    @DisplayName("D24 T-R1 - Una clave repetida se rechaza en la segunda aparicion")
    void aRepeatedKeyIsRejected() {
        assertEquals(only("criterion.criteria[1].key", "criteria_key_repeated"),
                validate(withCriteria(criterion("concepto", "A", "D", 60), criterion("concepto", "B", "D", 40))));
    }

    @Test
    @DisplayName("D24 T-R1 - El nombre es obligatorio y tiene hasta 100 caracteres")
    void theNameIsRequiredAndBounded() {
        assertEquals(only("criterion.criteria[0].name", "criteria_name_required"),
                validate(withCriteria(criterion("concepto", "  ", "D", 100))));
        final ObjectNode noName = criterion("concepto", "x", "D", 100);
        noName.remove("name");
        assertEquals(only("criterion.criteria[0].name", "criteria_name_required"), validate(withCriteria(noName)));
        assertEquals(only("criterion.criteria[0].name", "criteria_name_too_long"),
                validate(withCriteria(criterion("concepto", "n".repeat(101), "D", 100))));
    }

    @Test
    @DisplayName("D24 T-R1 - La descripcion es obligatoria y tiene hasta 1000 caracteres")
    void theDescriptionIsRequiredAndBounded() {
        assertEquals(only("criterion.criteria[0].description", "criteria_description_required"),
                validate(withCriteria(criterion("concepto", "N", "", 100))));
        assertEquals(only("criterion.criteria[0].description", "criteria_description_too_long"),
                validate(withCriteria(criterion("concepto", "N", "d".repeat(1001), 100))));
        assertTrue(validate(withCriteria(criterion("concepto", "N", "d".repeat(1000), 100))).isEmpty());
    }

    @Test
    @DisplayName("D24 T-R1 - Un peso 0, negativo, mayor que 100, texto o ausente se rechaza en criterion.criteria[1].weight")
    void anInvalidWeightIsRejected() {
        for (final Object weight : new Object[] {0, -10, 100.01, "40", null}) {
            assertEquals(only("criterion.criteria[1].weight", "criteria_weight_invalid"),
                    validate(withCriteria(criterion("a", "A", "D", 60), criterion("b", "B", "D", weight))),
                    String.valueOf(weight));
        }
        assertEquals(only("criterion.criteria[0].weight", "criteria_weight_invalid"),
                validate(json("{\"criteria\":[{\"key\":\"a\",\"name\":\"A\",\"description\":\"D\",\"weight\":1e400}]}")));
    }

    @Test
    @DisplayName("D24 T-R1 - Pesos que suman 99.90 o 100.10 se rechazan en criterion.criteria, fuera de la tolerancia 0,05")
    void weightsOutsideTheSumToleranceAreRejected() {
        assertEquals(only("criterion.criteria", "criteria_weights_sum"),
                validate(json("{\"criteria\":["
                        + "{\"key\":\"a\",\"name\":\"A\",\"description\":\"a\",\"weight\":60},"
                        + "{\"key\":\"b\",\"name\":\"B\",\"description\":\"b\",\"weight\":39.90}]}")));
        assertEquals(only("criterion.criteria", "criteria_weights_sum"),
                validate(withCriteria(criterion("a", "A", "D", 60), criterion("b", "B", "D", 40.10))));
        assertEquals(only("criterion.criteria", "criteria_weights_sum"),
                validate(withCriteria(criterion("a", "A", "D", 60), criterion("b", "B", "D", 41))));
    }

    @Test
    @DisplayName("D24 T-R1 - Pesos que suman 100 con una tolerancia de 0,05 se aceptan (3 x 33,33 = 99,99; 99,95; 100,05)")
    void weightsWithinTheSumToleranceAreValid() {
        assertTrue(validate(withCriteria(criterion("a", "A", "D", 33.33), criterion("b", "B", "D", 33.33),
                criterion("c", "C", "D", 33.33))).isEmpty());
        assertTrue(validate(withCriteria(criterion("a", "A", "D", 60), criterion("b", "B", "D", 39.95))).isEmpty());
        assertTrue(validate(withCriteria(criterion("a", "A", "D", 60), criterion("b", "B", "D", 40.05))).isEmpty());
    }

    @Test
    @DisplayName("D24 T-R1 - Con un peso invalido no se informa ademas la suma")
    void anInvalidWeightDoesNotAlsoReportTheSum() {
        assertEquals(only("criterion.criteria[0].weight", "criteria_weight_invalid"),
                validate(withCriteria(criterion("a", "A", "D", 0), criterion("b", "B", "D", 40))));
    }

    @Test
    @DisplayName("D24 T-R1 - Nombres, descripciones y grading_instructions juntos no pasan de 4000 caracteres")
    void theCombinedTextIsBounded() {
        // 4 x (1 + 1000) = 4004 caracteres solo en criterios.
        final JsonNode tooMuch = withCriteria(criterion("a", "A", "a".repeat(1000), 25),
                criterion("b", "B", "b".repeat(1000), 25), criterion("c", "C", "c".repeat(1000), 25),
                criterion("d", "D", "d".repeat(1000), 25));
        assertEquals(only("criterion.criteria", "criteria_text_too_long"), validate(tooMuch));

        // 3 x 1000 + 3 nombres = 3003; con 997 de instruccion general son 4000 justos, y con 998 se pasa.
        final ObjectNode exact = (ObjectNode) withCriteria(criterion("a", "A", "a".repeat(1000), 30),
                criterion("b", "B", "b".repeat(1000), 30), criterion("c", "C", "c".repeat(1000), 40));
        exact.put("grading_instructions", "g".repeat(997));
        assertTrue(validate(exact).isEmpty());
        exact.put("grading_instructions", "g".repeat(998));
        assertEquals(only("criterion.criteria", "criteria_text_too_long"), validate(exact));
    }

    @Test
    @DisplayName("D24 T-R1 - Varios errores se informan juntos, cada uno con su ruta")
    void severalErrorsAreReportedWithTheirPath() {
        assertEquals(List.of(new PayloadViolation("criterion.criteria[0].name", CODE + "criteria_name_required"),
                        new PayloadViolation("criterion.criteria[1].key", CODE + "criteria_key_invalid"),
                        new PayloadViolation("criterion.criteria[1].weight", CODE + "criteria_weight_invalid")),
                validate(withCriteria(criterion("a", "", "D", 60), criterion("B", "B", "D", 0))));
    }

    @Test
    @DisplayName("D24 T-R1 - saved_rubric_ref incompleto o invalido se rechaza por su campo")
    void anInvalidSavedRubricRefIsRejected() {
        assertEquals(only("criterion.saved_rubric_ref", "saved_rubric_ref_invalid"),
                validate(json("{\"saved_rubric_ref\":\"abc\"}")));
        assertEquals(only("criterion.saved_rubric_ref.id", "saved_rubric_ref_invalid"),
                validate(json("{\"saved_rubric_ref\":{\"id\":\"no-es-uuid\",\"version\":1}}")));
        assertEquals(only("criterion.saved_rubric_ref.id", "saved_rubric_ref_invalid"),
                validate(json("{\"saved_rubric_ref\":{\"id\":\"1-2-3-4-5\",\"version\":1}}")));
        assertEquals(only("criterion.saved_rubric_ref.version", "saved_rubric_ref_invalid"),
                validate(json("{\"saved_rubric_ref\":{\"id\":\"3f2a1c4e-8b7d-4e6f-9a0b-1c2d3e4f5a6b\",\"version\":0}}")));
        assertEquals(only("criterion.saved_rubric_ref.version", "saved_rubric_ref_invalid"),
                validate(json("{\"saved_rubric_ref\":{\"id\":\"3f2a1c4e-8b7d-4e6f-9a0b-1c2d3e4f5a6b\"}}")));
    }

    @Test
    @DisplayName("D24 T-R4 - Cada criterio puede decir de que criterio guardado se copio, con saved_criterion_ref")
    void aCriterionMayCarryItsSavedCriterionRef() {
        final ObjectNode criterion = (ObjectNode) twoCriteria();
        ((ObjectNode) criterion.get("criteria").get(0)).set("saved_criterion_ref",
                json("{\"id\":\"3f2a1c4e-8b7d-4e6f-9a0b-1c2d3e4f5a6b\",\"version\":2}"));
        ((ObjectNode) criterion.get("criteria").get(1)).putNull("saved_criterion_ref");

        assertTrue(validate(criterion).isEmpty());
    }

    @Test
    @DisplayName("D24 T-R4 - saved_criterion_ref incompleto o invalido se rechaza en el campo de su criterio")
    void anInvalidSavedCriterionRefIsRejected() {
        final ObjectNode notAnObject = (ObjectNode) twoCriteria();
        ((ObjectNode) notAnObject.get("criteria").get(1)).put("saved_criterion_ref", "abc");
        assertEquals(only("criterion.criteria[1].saved_criterion_ref", "saved_criterion_ref_invalid"),
                validate(notAnObject));

        final ObjectNode badId = (ObjectNode) twoCriteria();
        ((ObjectNode) badId.get("criteria").get(0)).set("saved_criterion_ref",
                json("{\"id\":\"no-es-uuid\",\"version\":1}"));
        assertEquals(only("criterion.criteria[0].saved_criterion_ref.id", "saved_criterion_ref_invalid"),
                validate(badId));

        final ObjectNode noVersion = (ObjectNode) twoCriteria();
        ((ObjectNode) noVersion.get("criteria").get(0)).set("saved_criterion_ref",
                json("{\"id\":\"3f2a1c4e-8b7d-4e6f-9a0b-1c2d3e4f5a6b\"}"));
        assertEquals(only("criterion.criteria[0].saved_criterion_ref.version", "saved_criterion_ref_invalid"),
                validate(noVersion));
    }
}
