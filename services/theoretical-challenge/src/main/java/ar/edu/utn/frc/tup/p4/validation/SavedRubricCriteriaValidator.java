package ar.edu.utn.frc.tup.p4.validation;

import ar.edu.utn.frc.tup.p4.dtos.library.SavedRubricCriterionRequest;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedRubricRequest;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.validation.impl.RubricCriteriaRules;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;

/**
 * D24 T-R4 - Valida los criterios de una rubrica guardada con {@link RubricCriteriaRules}, las mismas reglas y
 * los mismos codigos que la pregunta, asi una rubrica de la biblioteca siempre se puede cargar en una pregunta.
 *
 * <p>La rubrica escrita y los criterios son dos cosas distintas, como en la pregunta: una rubrica guardada puede
 * traer las dos, o solo una. Sin criterios es una rubrica de solo texto y {@code general_instructions} pasa a ser
 * obligatoria, con el mismo tope que el {@code grading_instructions} de la pregunta. Con criterios, el texto sigue
 * opcional y cuenta para el tope conjunto. Los codigos de error estan en la documentacion de los endpoints.</p>
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class SavedRubricCriteriaValidator implements ConstraintValidator<SavedRubricCriteria, SavedRubricRequest> {

    /** Una rubrica sin criterios ni texto: no tiene nada con que corregir. */
    private static final String CONTENT_REQUIRED = "library.rubric.content_required";

    /** El campo de los criterios, como viaja. */
    private static final String CRITERIA = "criteria";

    /** El campo del texto de la rubrica, como viaja. */
    private static final String GENERAL_INSTRUCTIONS = "general_instructions";

    /** Para armar los nodos que lee {@link RubricCriteriaRules}. */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * Valida los criterios y la instruccion general juntos, o solo el texto si la rubrica no trae criterios.
     *
     * @param request la rubrica; {@code null} lo cubre otra validacion
     * @param context donde se reportan los problemas, cada uno con su campo
     * @return {@code true} si los criterios son validos
     */
    @Override
    public boolean isValid(final SavedRubricRequest request, final ConstraintValidatorContext context) {
        if (request == null) {
            return true;
        }
        final List<PayloadViolation> violations = new ArrayList<>();
        final String text = request.generalInstructions();
        if (request.criteria().isEmpty()) {
            if (text == null || text.isBlank()) {
                violations.add(new PayloadViolation(GENERAL_INSTRUCTIONS, CONTENT_REQUIRED));
            } else if (RubricCriteriaRules.codePoints(text) > RubricCriteriaRules.MAX_GRADING_INSTRUCTIONS) {
                violations.add(new PayloadViolation(GENERAL_INSTRUCTIONS, RubricCriteriaRules.GRADING_INSTRUCTIONS_TOO_LONG));
            }
        } else {
            final ObjectNode holder = NODES.objectNode();
            holder.put(GENERAL_INSTRUCTIONS, text);
            violations.addAll(RubricCriteriaRules.validate(criteriaNode(request.criteria()),
                    holder.path(GENERAL_INSTRUCTIONS), CRITERIA));
        }
        if (violations.isEmpty()) {
            return true;
        }
        context.disableDefaultConstraintViolation();
        violations.forEach(violation -> report(context, violation));
        return false;
    }

    /**
     * Los elementos de una rubrica (o de un conjunto de penalizaciones) como los lee {@link RubricCriteriaRules}.
     *
     * @param criteria los elementos del pedido; uno {@code null} queda como objeto vacio
     * @return el arreglo
     */
    static JsonNode criteriaNode(final List<SavedRubricCriterionRequest> criteria) {
        final ArrayNode array = NODES.arrayNode();
        criteria.forEach(criterion -> {
            final ObjectNode node = array.addObject();
            if (criterion != null) {
                node.put("key", criterion.key());
                node.put("name", criterion.name());
                node.put("description", criterion.description());
                node.put("weight", criterion.weight());
            }
        });
        return array;
    }

    /**
     * Reporta un problema en su campo, con su codigo como mensaje.
     *
     * @param context   el contexto de la validacion
     * @param violation el problema, con la ruta separada por puntos
     */
    static void report(final ConstraintValidatorContext context, final PayloadViolation violation) {
        final String[] segments = violation.field().split("\\.");
        ConstraintValidatorContext.ConstraintViolationBuilder.NodeBuilderCustomizableContext node =
                context.buildConstraintViolationWithTemplate(violation.messageKey()).addPropertyNode(segments[0]);
        for (int i = 1; i < segments.length; i++) {
            node = node.addPropertyNode(segments[i]);
        }
        node.addConstraintViolation();
    }
}
