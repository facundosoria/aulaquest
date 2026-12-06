package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.grading.ScoringRule;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.validation.PayloadValidator;
import tools.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Valida verdadero/falso (HU12): el enunciado ya esta en {@code statement}, asi
 * que el payload no exige campos propios; {@code criterion.correct_value} tiene
 * que ser un booleano.
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class TrueFalsePayloadValidator implements PayloadValidator {

    /**
     * El tipo que valida esta clase.
     *
     * @return {@link ItemType#TRUE_FALSE}
     */
    @Override
    public ItemType supportedType() {
        return ItemType.TRUE_FALSE;
    }

    /**
     * Valida que el payload sea un objeto y que el criterion traiga su valor booleano.
     *
     * @param payload  un objeto JSON, sin campos propios exigidos
     * @param criterion debe traer {@code correct_value}, un booleano
     * @return los problemas encontrados, vacio si es valido
     */
    @Override
    public List<PayloadViolation> validate(final JsonNode payload, final JsonNode criterion) {
        final List<PayloadViolation> violations = new ArrayList<>();
        if (!payload.isObject()) {
            violations.add(new PayloadViolation("payload", "item.payload.true_false.must_be_object"));
        }

        // La entrada ya esta normalizada a snake_case.
        final JsonNode correctValue = criterion.path("correct_value");
        if (!correctValue.isBoolean()) {
            violations.add(new PayloadViolation("criterion.correct_value", "item.criterion.true_false.correct_value_required"));
        }
        // La penalizacion es opcional: sin scoring, un error vale 0 como siempre.
        if (!ScoringRule.hasValidFloor(criterion)) {
            violations.add(new PayloadViolation("criterion.scoring.floor", "item.criterion.scoring.floor_invalid"));
        }
        return violations;
    }
}
