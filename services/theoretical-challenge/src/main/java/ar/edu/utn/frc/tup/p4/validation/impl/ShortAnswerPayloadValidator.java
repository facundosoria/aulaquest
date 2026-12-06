package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.grading.RoscoPolicy;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.validation.PayloadValidator;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Valida respuesta corta (HU37, HU75): el payload no exige campos propios salvo
 * cuando se envían metadatos de El Rosco (HU75); {@code criterion.answers} debe
 * traer al menos una respuesta válida y no vacía.
 *
 * <p>Cuando se incluye metadata de El Rosco (HU75), {@code payload.letter} debe ser una
 * única letra mayúscula dentro del rango [A-ZÑ], y {@code payload.mode} debe ser exactamente
 * STARTS_WITH o CONTAINS. Asimismo, todas las respuestas aceptadas en el criterio deben
 * cumplir la condición de la letra respetando la 'ñ' como carácter independiente de la 'n',
 * y {@code criterion.fuzzy_tolerance}, de estar presente, debe ser un valor booleano estricto.</p>
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class ShortAnswerPayloadValidator implements PayloadValidator {

    /** Ruta al campo criterion.answers. */
    private static final String CRITERION_ANSWERS = "criterion.answers";

    /** Modo de coincidencia STARTS_WITH de El Rosco. */
    private static final String MODE_STARTS_WITH = "STARTS_WITH";

    /** Modo de coincidencia CONTAINS de El Rosco. */
    private static final String MODE_CONTAINS = "CONTAINS";

    /** Patrón de expresión regular para letras válidas de El Rosco: mayúsculas A-Z o Ñ. */
    private static final Pattern ROSCO_LETTER_PATTERN = Pattern.compile("^[A-ZÑ]$");

    /**
     * El tipo que valida esta clase.
     *
     * @return {@link ItemType#SHORT_ANSWER}
     */
    @Override
    public ItemType supportedType() {
        return ItemType.SHORT_ANSWER;
    }

    /**
     * Valida que el payload y el criterion cumplan con las reglas de respuesta corta y de El Rosco.
     *
     * @param payload   el nodo JSON de payload
     * @param criterion el nodo JSON de criterion
     * @return lista de violaciones encontradas, vacía si es válido
     */
    @Override
    public List<PayloadViolation> validate(final JsonNode payload, final JsonNode criterion) {
        final List<PayloadViolation> violations = new ArrayList<>();
        validatePayload(payload, violations);
        validateCriterion(criterion, violations);
        validateAnswersMatchRoscoCondition(payload, criterion, violations);
        return violations;
    }

    /**
     * Valida la estructura del payload y campos opcionales de El Rosco (HU75).
     *
     * @param payload    el nodo JSON de payload
     * @param violations lista acumuladora de violaciones
     */
    private void validatePayload(final JsonNode payload, final List<PayloadViolation> violations) {
        if (!payload.isObject()) {
            violations.add(new PayloadViolation("payload", "item.payload.short_answer.must_be_object"));
            return;
        }
        validateRoscoLetter(payload.path("letter"), violations);
        validateRoscoMode(payload.path("mode"), violations);
    }

    /**
     * Valida la letra de El Rosco si está presente en el payload (HU75).
     *
     * @param letterNode nodo JSON del campo letter
     * @param violations lista acumuladora de violaciones
     */
    private void validateRoscoLetter(final JsonNode letterNode, final List<PayloadViolation> violations) {
        if (letterNode.isMissingNode() || letterNode.isNull()) {
            return;
        }
        if (!letterNode.isString() || !ROSCO_LETTER_PATTERN
                .matcher(Normalizer.normalize(letterNode.stringValue().trim(), Normalizer.Form.NFC)).matches()) {
            violations.add(new PayloadViolation("payload.letter", "item.payload.short_answer.invalid_letter"));
        }
    }

    /**
     * Valida el modo de coincidencia de El Rosco si está presente en el payload (HU75).
     *
     * @param modeNode   nodo JSON del campo mode
     * @param violations lista acumuladora de violaciones
     */
    private void validateRoscoMode(final JsonNode modeNode, final List<PayloadViolation> violations) {
        if (modeNode.isMissingNode() || modeNode.isNull()) {
            return;
        }
        if (!modeNode.isString()) {
            violations.add(new PayloadViolation("payload.mode", "item.payload.short_answer.invalid_mode"));
            return;
        }
        final String modeStr = modeNode.stringValue().trim();
        if (!MODE_STARTS_WITH.equals(modeStr) && !MODE_CONTAINS.equals(modeStr)) {
            violations.add(new PayloadViolation("payload.mode", "item.payload.short_answer.invalid_mode"));
        }
    }

    /**
     * Valida el criterio de corrección de respuesta corta (HU37, HU75).
     *
     * @param criterion  el nodo JSON de criterion
     * @param violations lista acumuladora de violaciones
     */
    private void validateCriterion(final JsonNode criterion, final List<PayloadViolation> violations) {
        final JsonNode answers = criterion.path("answers");
        if (!answers.isArray() || answers.isEmpty()) {
            violations.add(new PayloadViolation(CRITERION_ANSWERS, "item.criterion.short_answer.answers_min_size"));
        } else if (!JsonArrays.isTextArray(answers)) {
            violations.add(new PayloadViolation(CRITERION_ANSWERS, "item.criterion.short_answer.answers_must_be_text"));
        } else if (JsonArrays.textValuesOf(answers).stream().anyMatch(String::isBlank)) {
            violations.add(new PayloadViolation(CRITERION_ANSWERS, "item.criterion.short_answer.answers_must_not_be_blank"));
        }

        final JsonNode fuzzyNode = criterion.path("fuzzy_tolerance");
        if (!fuzzyNode.isMissingNode() && !fuzzyNode.isNull() && !fuzzyNode.isBoolean()) {
            violations.add(new PayloadViolation("criterion.fuzzy_tolerance",
                    "item.criterion.short_answer.fuzzy_tolerance_must_be_boolean"));
        }
    }

    /**
     * Valida la coherencia pedagógica entre las respuestas aceptadas y la condición de letra y modo de El Rosco (HU75).
     * Preserva la 'ñ' como carácter independiente de la 'n' al evaluar la condición.
     *
     * @param payload    el nodo JSON de payload
     * @param criterion  el nodo JSON de criterion
     * @param violations lista acumuladora de violaciones
     */
    private void validateAnswersMatchRoscoCondition(final JsonNode payload, final JsonNode criterion,
                                                    final List<PayloadViolation> violations) {
        final JsonNode letterNode = payload.path("letter");
        final JsonNode modeNode = payload.path("mode");
        final JsonNode answersNode = criterion.path("answers");
        if (!letterNode.isString() || !modeNode.isString() || !answersNode.isArray()) {
            return;
        }
        final String rawLetter = Normalizer.normalize(letterNode.stringValue().trim(), Normalizer.Form.NFC);
        final String mode = modeNode.stringValue().trim();
        if (!ROSCO_LETTER_PATTERN.matcher(rawLetter).matches()
                || (!MODE_STARTS_WITH.equals(mode) && !MODE_CONTAINS.equals(mode))) {
            return;
        }
        final String letter = RoscoPolicy.normalize(rawLetter);
        for (final JsonNode answer : answersNode) {
            if (!answer.isString()) {
                continue;
            }
            final String ansNorm = RoscoPolicy.normalize(answer.stringValue());
            final boolean matchesCondition = MODE_STARTS_WITH.equals(mode)
                    ? ansNorm.startsWith(letter)
                    : ansNorm.contains(letter);
            if (!matchesCondition) {
                violations.add(new PayloadViolation(CRITERION_ANSWERS,
                        "item.criterion.short_answer.answer_does_not_match_letter_condition"));
                break;
            }
        }
    }

}
