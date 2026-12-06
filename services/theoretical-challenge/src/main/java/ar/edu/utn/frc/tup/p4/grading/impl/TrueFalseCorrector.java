package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.grading.Corrector;
import ar.edu.utn.frc.tup.p4.grading.ScoringRule;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;

/**
 * Corrige verdadero/falso (HU32): la respuesta {@code value} tiene que ser el mismo
 * booleano que el {@code correct_value} de la clave. Todo o nada.
 *
 * <p>Si contesta mal saca el piso de la pregunta ({@code scoring.floor}): 0, o
 * -100 % si el profesor quiere que el error reste lo que vale. Sin contestar,
 * 0: el piso castiga el error, no la pregunta en blanco.</p>
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class TrueFalseCorrector implements Corrector {

    /**
     * El tipo que corrige esta implementacion.
     *
     * @return el {@link ItemType} soportado
     */
    @Override
    public ItemType supportedType() {
        return ItemType.TRUE_FALSE;
    }

    /**
     * Compara el valor elegido con el correcto.
     *
     * @param criterion trae {@code correct_value}
     * @param response  trae {@code value}, un booleano; el texto {@code "true"} no cuenta
     * @return 1 si coinciden, el piso si contesto el otro valor, 0 si no contesto
     */
    @Override
    public BigDecimal score(final JsonNode criterion, final JsonNode response) {
        if (response == null || !response.isObject()) {
            return BigDecimal.ZERO;
        }
        final JsonNode value = response.path("value");
        final JsonNode correct = criterion.path("correct_value");
        if (!value.isBoolean() || !correct.isBoolean()) {
            return BigDecimal.ZERO;
        }
        return value.booleanValue() == correct.booleanValue() ? BigDecimal.ONE : ScoringRule.floorOf(criterion);
    }
}
