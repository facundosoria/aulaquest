package ar.edu.utn.frc.tup.p4.validation;

import ar.edu.utn.frc.tup.p4.dtos.library.SavedPenaltySetRequest;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.validation.impl.RubricCriteriaRules;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import tools.jackson.databind.node.MissingNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Penalizaciones (2026-11-12) - Valida las penalizaciones de un conjunto guardado con
 * {@link RubricCriteriaRules#validatePenalties}, las mismas reglas y codigos que la pregunta, asi un conjunto de la
 * biblioteca siempre se puede cargar en una pregunta. Un conjunto sin penalizaciones no tiene nada que aplicar:
 * {@code library.penalty_set.content_required}.
 *
 * <p>Un conjunto no trae criterios ni instruccion general: las claves que no pueden repetir las de los criterios y el
 * tope conjunto de texto se revisan de nuevo al guardar la pregunta que lo carga.</p>
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class SavedPenaltySetPenaltiesValidator
        implements ConstraintValidator<SavedPenaltySetPenalties, SavedPenaltySetRequest> {

    /** Un conjunto sin penalizaciones. */
    private static final String CONTENT_REQUIRED = "library.penalty_set.content_required";

    /** El campo de las penalizaciones, como viaja. */
    private static final String PENALTIES = "penalties";

    /**
     * Valida las penalizaciones del conjunto.
     *
     * @param request el conjunto; {@code null} lo cubre otra validacion
     * @param context donde se reportan los problemas, cada uno con su campo
     * @return {@code true} si son validas
     */
    @Override
    public boolean isValid(final SavedPenaltySetRequest request, final ConstraintValidatorContext context) {
        if (request == null) {
            return true;
        }
        final List<PayloadViolation> violations = new ArrayList<>();
        if (request.penalties().isEmpty()) {
            violations.add(new PayloadViolation(PENALTIES, CONTENT_REQUIRED));
        } else {
            violations.addAll(RubricCriteriaRules.validatePenalties(
                    SavedRubricCriteriaValidator.criteriaNode(request.asEntry().criteria()),
                    MissingNode.getInstance(), MissingNode.getInstance(), PENALTIES));
        }
        if (violations.isEmpty()) {
            return true;
        }
        context.disableDefaultConstraintViolation();
        violations.forEach(violation -> SavedRubricCriteriaValidator.report(context, violation));
        return false;
    }
}
