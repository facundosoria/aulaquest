package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.validation.PayloadValidator;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Valida la respuesta abierta (HU13): el enunciado ({@code statement}) es obligatorio. La consigna,
 * {@code payload.instructions}, es opcional: si falta o esta en blanco, se usa el enunciado donde se
 * necesite (ver {@code OpenAnswerTexts.instructionsOrStatement}). Si viene, tiene que ser texto. La
 * rubrica, {@code criterion.rubric}, tambien es opcional (CA3).
 *
 * <p>No hay clave de correccion que contrastar con el payload: la rubrica es una
 * guia para el profesor que corrige, no algo que el servicio compare. Por eso un
 * {@code criterion} ausente es valido, y si viene, solo se exige que sea un objeto
 * y que la rubrica, si esta, sea texto.</p>
 *
 * <p>D19 (acuerdo LLM-Teoricos 2026-10-23): el {@code criterion} puede llevar ademas
 * la rubrica o instruccion del docente para el camino con IA del corrector del Tema 07,
 * en dos claves opcionales que nunca llegan al alumno (como {@code rubric}):</p>
 * <ul>
 *   <li>{@code grading_instructions}: texto de hasta {@value RubricCriteriaRules#MAX_GRADING_INSTRUCTIONS} caracteres;</li>
 *   <li>{@code rubric_ref}: de que rubrica predefinida salio el texto, {@code { id, version }}. Si viene, se
 *       exige completo y con {@code grading_instructions}, igual que lo rechaza el Tema 07 con 400 (contrato
 *       tpi-llm#287 y D24); las reglas estan en {@link RubricRefRules}.</li>
 * </ul>
 *
 * <p>D24 (registro tpi-llm 2026-10-31): la rubrica tambien se puede armar con criterios, en dos claves
 * opcionales mas que tampoco llegan nunca al alumno:</p>
 * <ul>
 *   <li>{@code criteria}: hasta 10 criterios con nombre, descripcion y peso, con las reglas de
 *       {@link RubricCriteriaRules}, las mismas del Tema 07;</li>
 *   <li>{@code saved_rubric_ref}: de que rubrica guardada del curso se copiaron, {@code { id, version }}.</li>
 *   <li>{@code criteria[i].saved_criterion_ref} (T-R4): de que criterio guardado del curso se copio cada uno,
 *       con la misma forma.</li>
 * </ul>
 * <p>Sin {@code criteria} (ausente, {@code null} o vacia), la pregunta se valida exactamente igual que antes.</p>
 * <p>Penalizaciones (2026-11-12): {@code penalties} ({@link RubricCriteriaRules#validatePenalties}, suman hasta 100),
 * {@code saved_penalty_set_ref} y {@code penalties[i].saved_penalty_ref}, con o sin criterios. Como estos, no se atan
 * a {@code ai_correction} (HU123): sin IA el Tema 07 no las aplica y el front no las ofrece.</p>
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class OpenAnswerPayloadValidator implements PayloadValidator {

    /** D24: version minima de una referencia a la biblioteca: la primera version es la 1. */
    private static final int MIN_RUBRIC_REF_VERSION = 1;

    /** D24: el codigo de una referencia a rubrica guardada incompleta o invalida. */
    private static final String SAVED_RUBRIC_REF_INVALID = "item.criterion.open_answer.saved_rubric_ref_invalid";

    /** D24 T-R4: el codigo de una referencia a criterio guardado incompleta o invalida. */
    private static final String SAVED_CRITERION_REF_INVALID =
            "item.criterion.open_answer.saved_criterion_ref_invalid";

    /** Penalizaciones: el codigo de una referencia a conjunto de penalizaciones guardado incompleta o invalida. */
    private static final String SAVED_PENALTY_SET_REF_INVALID =
            "item.criterion.open_answer.saved_penalty_set_ref_invalid";

    /** Penalizaciones: el codigo de una referencia a penalizacion guardada incompleta o invalida. */
    private static final String SAVED_PENALTY_REF_INVALID = "item.criterion.open_answer.saved_penalty_ref_invalid";

    /**
     * El tipo que valida esta clase.
     *
     * @return {@link ItemType#OPEN_ANSWER}
     */
    @Override
    public ItemType supportedType() {
        return ItemType.OPEN_ANSWER;
    }

    /**
     * La rubrica es opcional (CA3): sin {@code criterion}, la pregunta se guarda igual.
     *
     * @return siempre {@code false}
     */
    @Override
    public boolean criterionRequired() {
        return false;
    }

    /**
     * Valida que la consigna, si viene, sea texto; que la rubrica, si viene, sea texto; y que la rubrica o
     * instruccion del docente (D19), si viene, respete sus limites. La consigna es opcional: ausente, {@code null}
     * o en blanco es valida, y en ese caso se usa el enunciado.
     *
     * @param payload   puede traer {@code instructions}, que si viene debe ser texto
     * @param criterion {@code null}, ausente o un objeto con {@code rubric}, {@code grading_instructions},
     *                  {@code rubric_ref}, {@code criteria} y {@code saved_rubric_ref} opcionales
     * @return los problemas encontrados, vacio si es valido
     */
    @Override
    public List<PayloadViolation> validate(final JsonNode payload, final JsonNode criterion) {
        final List<PayloadViolation> violations = new ArrayList<>();
        if (!payload.isObject()) {
            // Sin esta guarda, un payload que no es objeto (p. ej. un arreglo) pasaria: su consigna queda ausente.
            violations.add(new PayloadViolation("payload", "item.payload.open_answer.must_be_object"));
        } else {
            final JsonNode instructions = payload.path("instructions");
            if (!instructions.isMissingNode() && !instructions.isNull() && !instructions.isString()) {
                violations.add(new PayloadViolation("payload.instructions",
                        "item.payload.open_answer.instructions_must_be_text"));
            }
        }

        if (criterion == null || criterion.isNull() || criterion.isMissingNode()) {
            return violations;
        }
        if (!criterion.isObject()) {
            violations.add(new PayloadViolation("criterion", "item.criterion.open_answer.must_be_object"));
            return violations;
        }
        final JsonNode rubric = criterion.path("rubric");
        if (!rubric.isMissingNode() && !rubric.isNull() && !rubric.isString()) {
            violations.add(new PayloadViolation("criterion.rubric", "item.criterion.open_answer.rubric_must_be_text"));
        }
        validateGradingInstructions(criterion.path("grading_instructions"), violations);
        violations.addAll(RubricRefRules.validate(criterion));
        // D24: con criterios, grading_instructions sigue opcional y pasa a ser la instruccion general de todos.
        violations.addAll(RubricCriteriaRules.validate(criterion.path("criteria"),
                criterion.path("grading_instructions"), "criterion.criteria"));
        validateSavedRef(criterion.path("saved_rubric_ref"), "criterion.saved_rubric_ref", SAVED_RUBRIC_REF_INVALID,
                violations);
        validateEntryRefs(criterion.path("criteria"), "criterion.criteria", "saved_criterion_ref",
                SAVED_CRITERION_REF_INVALID, violations);
        // Penalizaciones: con o sin criterios; sus pesos suman hasta 100 y sus claves no repiten las de los criterios.
        violations.addAll(RubricCriteriaRules.validatePenalties(criterion.path("penalties"), criterion.path("criteria"),
                criterion.path("grading_instructions"), "criterion.penalties"));
        validateSavedRef(criterion.path("saved_penalty_set_ref"), "criterion.saved_penalty_set_ref",
                SAVED_PENALTY_SET_REF_INVALID, violations);
        validateEntryRefs(criterion.path("penalties"), "criterion.penalties", "saved_penalty_ref",
                SAVED_PENALTY_REF_INVALID, violations);
        return violations;
    }

    /**
     * La referencia a la biblioteca de cada entrada de una lista (criterio o penalizacion), si viene.
     *
     * @param list       la lista; si no es una lista, no hay nada que revisar
     * @param path       la ruta de la lista en los errores
     * @param field      el campo de la referencia en cada entrada
     * @param code       el codigo del error
     * @param violations donde se suman los problemas
     */
    private void validateEntryRefs(final JsonNode list, final String path, final String field, final String code,
                                   final List<PayloadViolation> violations) {
        if (!list.isArray()) {
            return;
        }
        for (int index = 0; index < list.size(); index++) {
            validateSavedRef(list.get(index).path(field), path + "[" + index + "]." + field, code, violations);
        }
    }

    /**
     * D24 - De que rubrica o criterio guardado de la biblioteca del curso se copio, si viene, se exige completo:
     * {@code id} (un UUID) y {@code version} (entero desde {@value #MIN_RUBRIC_REF_VERSION}). Es solo
     * trazabilidad: el texto ya esta copiado en la pregunta y no cambia si lo guardado cambia.
     *
     * @param savedRef   el valor de {@code saved_rubric_ref} o de {@code criteria[i].saved_criterion_ref}
     * @param path       la ruta del campo en los errores
     * @param code       el codigo del error
     * @param violations donde se suman los problemas
     */
    private void validateSavedRef(final JsonNode savedRef, final String path, final String code,
                                  final List<PayloadViolation> violations) {
        if (savedRef.isMissingNode() || savedRef.isNull()) {
            return;
        }
        if (!savedRef.isObject()) {
            violations.add(new PayloadViolation(path, code));
            return;
        }
        if (!isUuid(savedRef.path("id"))) {
            violations.add(new PayloadViolation(path + ".id", code));
        }
        final JsonNode version = savedRef.path("version");
        if (!version.isIntegralNumber() || !version.canConvertToInt() || version.asInt() < MIN_RUBRIC_REF_VERSION) {
            violations.add(new PayloadViolation(path + ".version", code));
        }
    }

    private static boolean isUuid(final JsonNode id) {
        if (!id.isString()) {
            return false;
        }
        try {
            // UUID.fromString acepta formas cortas como "1-2-3-4-5": se exige que vuelva igual, en minusculas o no.
            return UUID.fromString(id.stringValue()).toString().equalsIgnoreCase(id.stringValue());
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    /**
     * D19 - La rubrica o instruccion del docente, si viene, es texto y no pasa el tope.
     *
     * @param gradingInstructions el valor de {@code grading_instructions}
     * @param violations          donde se suman los problemas
     */
    private void validateGradingInstructions(final JsonNode gradingInstructions, final List<PayloadViolation> violations) {
        if (gradingInstructions.isMissingNode() || gradingInstructions.isNull()) {
            return;
        }
        if (!gradingInstructions.isString()) {
            violations.add(new PayloadViolation("criterion.grading_instructions",
                    "item.criterion.open_answer.grading_instructions_must_be_text"));
            return;
        }
        if (RubricCriteriaRules.codePoints(gradingInstructions.stringValue())
                > RubricCriteriaRules.MAX_GRADING_INSTRUCTIONS) {
            violations.add(new PayloadViolation("criterion.grading_instructions",
                    RubricCriteriaRules.GRADING_INSTRUCTIONS_TOO_LONG));
        }
    }
}
