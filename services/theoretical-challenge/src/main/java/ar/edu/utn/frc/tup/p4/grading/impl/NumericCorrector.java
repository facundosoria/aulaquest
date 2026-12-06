package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.grading.Corrector;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;

/**
 * Corrige numerica (HU41): acierta si la respuesta del alumno cae dentro del
 * margen de error de {@code criterion.expected_value} declarado en HU37.
 *
 * <p>La regla es todo o nada: el limite es inclusivo ({@code <=}) y la diferencia se calcula
 * con {@link BigDecimal}, sin pasar por {@code double}. Si falta {@code value},
 * {@code expected_value} o {@code tolerance}, o alguno no es un numero, la respuesta no acierta.</p>
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class NumericCorrector implements Corrector {

    /**
     * El tipo que corrige esta implementacion.
     *
     * @return el {@link ItemType} soportado
     */
    @Override
    public ItemType supportedType() {
        return ItemType.NUMERIC;
    }

    /**
     * Compara la respuesta del alumno contra el valor esperado, dentro del margen.
     *
     * @param criterion trae {@code expected_value} y {@code tolerance} (HU37)
     * @param response  trae {@code value}, el numero que respondio el alumno
     * @return 1 si {@code |value - expected_value| <= tolerance}, 0 en cualquier otro caso
     */
    @Override
    public BigDecimal score(final JsonNode criterion, final JsonNode response) {
        if (response == null || !response.isObject()) {
            return BigDecimal.ZERO;
        }
        final JsonNode value = response.path("value");
        final JsonNode expectedValue = criterion.path("expected_value");
        final JsonNode tolerance = criterion.path("tolerance");
        if (!value.isNumber() || !expectedValue.isNumber() || !tolerance.isNumber()) {
            return BigDecimal.ZERO;
        }

        final BigDecimal difference = value.decimalValue().subtract(expectedValue.decimalValue()).abs();
        return difference.compareTo(tolerance.decimalValue()) <= 0 ? BigDecimal.ONE : BigDecimal.ZERO;
    }
}
