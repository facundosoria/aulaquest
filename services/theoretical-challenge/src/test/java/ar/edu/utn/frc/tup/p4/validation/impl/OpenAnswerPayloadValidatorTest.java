package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** HU13 - CA3: la consigna y la rubrica son opcionales; si la consigna viene, tiene que ser texto. */
class OpenAnswerPayloadValidatorTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final OpenAnswerPayloadValidator validator = new OpenAnswerPayloadValidator();

    private static JsonNode json(final String raw) {
        return MAPPER.readTree(raw);
    }

    @Test
    @DisplayName("Valida OPEN_ANSWER y no exige criterion")
    void supportsOpenAnswerWithOptionalCriterion() {
        assertEquals(ItemType.OPEN_ANSWER, validator.supportedType());
        assertFalse(validator.criterionRequired());
    }

    @Test
    @DisplayName("CA3 - Con consigna y rubrica es valida")
    void instructionsAndRubricAreValid() {
        assertTrue(validator.validate(json("{\"instructions\":\"Explica\"}"), json("{\"rubric\":\"Guia\"}")).isEmpty());
    }

    @Test
    @DisplayName("CA3 - Sin criterion, con un criterion vacio o con la rubrica en null es valida")
    void aMissingRubricIsValid() {
        final JsonNode payload = json("{\"instructions\":\"Explica\"}");
        assertTrue(validator.validate(payload, null).isEmpty());
        assertTrue(validator.validate(payload, MissingNode.getInstance()).isEmpty());
        assertTrue(validator.validate(payload, json("null")).isEmpty());
        assertTrue(validator.validate(payload, json("{}")).isEmpty());
        assertTrue(validator.validate(payload, json("{\"rubric\":null}")).isEmpty());
    }

    @Test
    @DisplayName("Consigna opcional - Sin consigna, con null o en blanco es valida; se usara el enunciado")
    void instructionsAreOptional() {
        for (final String payload : List.of("{}", "{\"instructions\":null}", "{\"instructions\":\"   \"}",
                "{\"instructions\":\"\"}")) {
            assertTrue(validator.validate(json(payload), null).isEmpty(), payload);
        }
    }

    @Test
    @DisplayName("Consigna opcional - Una consigna que no es texto se rechaza en payload.instructions")
    void instructionsThatAreNotTextAreRejected() {
        for (final String payload : List.of("{\"instructions\":3}", "{\"instructions\":true}", "{\"instructions\":[\"a\"]}")) {
            assertEquals(List.of(new PayloadViolation("payload.instructions",
                    "item.payload.open_answer.instructions_must_be_text")), validator.validate(json(payload), null), payload);
        }
    }

    @Test
    @DisplayName("Un payload que no es objeto se rechaza")
    void aPayloadThatIsNotAnObjectIsRejected() {
        assertEquals(List.of(new PayloadViolation("payload", "item.payload.open_answer.must_be_object")),
                validator.validate(json("[]"), null));
    }

    @Test
    @DisplayName("Un criterion que no es objeto se rechaza")
    void aCriterionThatIsNotAnObjectIsRejected() {
        assertEquals(List.of(new PayloadViolation("criterion", "item.criterion.open_answer.must_be_object")),
                validator.validate(json("{\"instructions\":\"Explica\"}"), json("\"Guia\"")));
    }

    @Test
    @DisplayName("Una rubrica que no es texto se rechaza")
    void aRubricThatIsNotTextIsRejected() {
        assertEquals(List.of(new PayloadViolation("criterion.rubric", "item.criterion.open_answer.rubric_must_be_text")),
                validator.validate(json("{\"instructions\":\"Explica\"}"), json("{\"rubric\":[\"a\"]}")));
    }

    @Test
    @DisplayName("D19 - Con grading_instructions y rubric_ref completos es valida")
    void gradingInstructionsAndRubricRefAreValid() {
        assertTrue(validator.validate(json("{\"instructions\":\"Explica\"}"),
                json("{\"grading_instructions\":\"Evalua la claridad\",\"rubric_ref\":{\"id\":\"r-1\",\"version\":2}}"))
                .isEmpty());
    }

    @Test
    @DisplayName("D19 - grading_instructions de mas de 4000 caracteres se rechaza")
    void gradingInstructionsTooLongIsRejected() {
        final String tooLong = "a".repeat(4001);
        assertEquals(List.of(new PayloadViolation("criterion.grading_instructions",
                        "item.criterion.open_answer.grading_instructions_too_long")),
                validator.validate(json("{\"instructions\":\"Explica\"}"),
                        json("{\"grading_instructions\":\"" + tooLong + "\"}")));
    }

    @Test
    @DisplayName("D19 - grading_instructions que no es texto se rechaza")
    void gradingInstructionsThatIsNotTextIsRejected() {
        assertEquals(List.of(new PayloadViolation("criterion.grading_instructions",
                        "item.criterion.open_answer.grading_instructions_must_be_text")),
                validator.validate(json("{\"instructions\":\"Explica\"}"), json("{\"grading_instructions\":5}")));
    }

    @Test
    @DisplayName("D24 - rubric_ref sin grading_instructions, o con ella en blanco, se rechaza como en el Tema 07")
    void aRubricRefWithoutGradingInstructionsIsRejected() {
        final JsonNode payload = json("{\"instructions\":\"Explica\"}");
        final List<PayloadViolation> expected = List.of(new PayloadViolation("criterion.rubric_ref",
                "item.criterion.open_answer.rubric_ref_requires_grading_instructions"));
        assertEquals(expected, validator.validate(payload, json("{\"rubric_ref\":{\"id\":\"r-1\",\"version\":2}}")));
        assertEquals(expected, validator.validate(payload,
                json("{\"grading_instructions\":\"   \",\"rubric_ref\":{\"id\":\"r-1\",\"version\":2}}")));
        assertEquals(expected, validator.validate(payload,
                json("{\"grading_instructions\":null,\"rubric_ref\":{\"id\":\"r-1\",\"version\":2}}")));
        assertEquals(List.of(new PayloadViolation("criterion.grading_instructions",
                                "item.criterion.open_answer.grading_instructions_must_be_text"),
                        expected.get(0)),
                validator.validate(payload, json("{\"grading_instructions\":5,\"rubric_ref\":{\"id\":\"r-1\",\"version\":2}}")));
    }

    @Test
    @DisplayName("D19 - rubric_ref incompleto o invalido se rechaza por su campo en snake_case")
    void anIncompleteRubricRefIsRejected() {
        final JsonNode payload = json("{\"instructions\":\"Explica\"}");
        assertEquals(List.of(new PayloadViolation("criterion.rubric_ref.version",
                        "item.criterion.open_answer.rubric_ref_version_invalid")),
                validator.validate(payload, json("{\"grading_instructions\":\"Evalua\",\"rubric_ref\":{\"id\":\"r-1\"}}")));
        assertEquals(List.of(new PayloadViolation("criterion.rubric_ref.version",
                        "item.criterion.open_answer.rubric_ref_version_invalid")),
                validator.validate(payload, json("{\"grading_instructions\":\"Evalua\",\"rubric_ref\":{\"id\":\"r-1\",\"version\":0}}")));
        assertEquals(List.of(new PayloadViolation("criterion.rubric_ref.id",
                        "item.criterion.open_answer.rubric_ref_id_required")),
                validator.validate(payload, json("{\"grading_instructions\":\"Evalua\",\"rubric_ref\":{\"version\":1}}")));
        assertEquals(List.of(new PayloadViolation("criterion.rubric_ref.id",
                        "item.criterion.open_answer.rubric_ref_id_too_long")),
                validator.validate(payload, json("{\"grading_instructions\":\"Evalua\",\"rubric_ref\":{\"id\":\"" + "x".repeat(101) + "\",\"version\":1}}")));
        assertEquals(List.of(new PayloadViolation("criterion.rubric_ref",
                        "item.criterion.open_answer.rubric_ref_must_be_object")),
                validator.validate(payload, json("{\"rubric_ref\":\"r-1\"}")));
    }
}

