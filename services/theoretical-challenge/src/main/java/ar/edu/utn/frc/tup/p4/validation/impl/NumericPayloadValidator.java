package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.validation.PayloadValidator;
import tools.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Valida numerica (HU37): el payload no exige campos propios;
 * {@code criterion.expected_value} y {@code criterion.tolerance} son
 * obligatorios y numericos, con {@code tolerance} mayor o igual a cero.
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class NumericPayloadValidator implements PayloadValidator {

    /**
     * El tipo que valida esta clase.
     *
     * @return {@link ItemType#NUMERIC}
     */
    @Override
    public ItemType supportedType() {
        return ItemType.NUMERIC;
    }

    /**
     * Valida que el payload sea un objeto y que el criterion traiga un valor
     * esperado numerico y un margen de error no negativo.
     *
     * @param payload  un objeto JSON, sin campos propios exigidos
     * @param criterion debe traer {@code expected_value} y {@code tolerance}, ambos numericos
     * @return los problemas encontrados, vacio si es valido
     */
    @Override
    public List<PayloadViolation> validate(final JsonNode payload, final JsonNode criterion) {
        final List<PayloadViolation> violations = new ArrayList<>();
        if (!payload.isObject()) {
            violations.add(new PayloadViolation("payload", "item.payload.numeric.must_be_object"));
        }

        // La entrada ya esta normalizada a snake_case.
        final JsonNode expectedValue = criterion.path("expected_value");
        if (!JsonNumbers.isFinite(expectedValue)) {
            violations.add(new PayloadViolation("criterion.expected_value", "item.criterion.numeric.expected_value_required"));
        }

        final JsonNode tolerance = criterion.path("tolerance");
        if (!JsonNumbers.isFinite(tolerance)) {
            violations.add(new PayloadViolation("criterion.tolerance", "item.criterion.numeric.tolerance_required"));
        } else if (tolerance.asDouble() < 0) {
            violations.add(new PayloadViolation("criterion.tolerance", "item.criterion.numeric.tolerance_negative"));
        }
        return violations;
    }
}
