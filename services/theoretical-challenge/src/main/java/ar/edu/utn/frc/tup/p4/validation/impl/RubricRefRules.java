package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

/**
 * D19 y D24: las reglas de {@code criterion.rubric_ref}, de que rubrica predefinida del Tema 07 salio el texto.
 *
 * <ul>
 *   <li>Si viene, se exige completo: {@code id} (texto de hasta {@value #MAX_ID_LENGTH} caracteres) y
 *       {@code version} (entero desde {@value #MIN_VERSION}), igual que lo rechaza el Tema 07 con 400 (contrato
 *       tpi-llm#287).</li>
 *   <li>D24: necesita {@code grading_instructions} con el texto, porque el Tema 07 responde 400 a un
 *       {@code rubric_ref} sin el.</li>
 * </ul>
 *
 * <p>Vive aparte de {@link OpenAnswerPayloadValidator} para que el validador de la abierta no siga creciendo con
 * cada regla de la rubrica, igual que {@link RubricCriteriaRules}.</p>
 */
final class RubricRefRules {

    /** D19: tope del identificador de la rubrica predefinida. */
    static final int MAX_ID_LENGTH = 100;

    /** D19: version minima: la primera version es la 1. */
    static final int MIN_VERSION = 1;

    /** El campo, como viaja. */
    private static final String FIELD = "criterion.rubric_ref";

    /** Prefijo de los codigos de error, el mismo de los criterios. */
    private static final String CODE = RubricCriteriaRules.CODE;

    private RubricRefRules() {
    }

    /**
     * Valida {@code rubric_ref}. Ausente o {@code null} es valido.
     *
     * <p>Si {@code grading_instructions} viene pero no es texto, el validador de la abierta ya lo marca: salen los
     * dos problemas.</p>
     *
     * @param criterion el criterion de la pregunta, ya comprobado que es un objeto
     * @return los problemas encontrados, cada uno con su ruta; vacio si es valido
     */
    static List<PayloadViolation> validate(final JsonNode criterion) {
        final List<PayloadViolation> violations = new ArrayList<>();
        final JsonNode rubricRef = criterion.path("rubric_ref");
        if (rubricRef.isMissingNode() || rubricRef.isNull()) {
            return violations;
        }
        if (!rubricRef.isObject()) {
            violations.add(new PayloadViolation(FIELD, CODE + "rubric_ref_must_be_object"));
            return violations;
        }
        final JsonNode id = rubricRef.path("id");
        if (!id.isString() || id.stringValue().isBlank()) {
            violations.add(new PayloadViolation(FIELD + ".id", CODE + "rubric_ref_id_required"));
        } else if (id.stringValue().codePointCount(0, id.stringValue().length()) > MAX_ID_LENGTH) {
            violations.add(new PayloadViolation(FIELD + ".id", CODE + "rubric_ref_id_too_long"));
        }
        final JsonNode version = rubricRef.path("version");
        if (!version.isIntegralNumber() || !version.canConvertToInt() || version.asInt() < MIN_VERSION) {
            violations.add(new PayloadViolation(FIELD + ".version", CODE + "rubric_ref_version_invalid"));
        }
        final JsonNode gradingInstructions = criterion.path("grading_instructions");
        if (!gradingInstructions.isString() || gradingInstructions.stringValue().isBlank()) {
            violations.add(new PayloadViolation(FIELD, CODE + "rubric_ref_requires_grading_instructions"));
        }
        return violations;
    }
}
