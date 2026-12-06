package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.grading.Corrector;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Corrige emparejar (HU32-CA2): puntaje parcial, proporcional a los pares acertados
 * sobre los pares de la clave.
 *
 * <p>Si el alumno repite un elemento izquierdo, cuenta solo el primero: repetir el mismo
 * par no suma aciertos. Un par mal formado se ignora sin anular a los demas.</p>
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class MatchingCorrector implements Corrector {

    /** Precision de la fraccion; el redondeo a 2 decimales se hace sobre los puntos. */
    private static final MathContext FRACTION_PRECISION = MathContext.DECIMAL64;

    /**
     * El tipo que corrige esta implementacion.
     *
     * @return el {@link ItemType} soportado
     */
    @Override
    public ItemType supportedType() {
        return ItemType.MATCHING;
    }

    /**
     * Cuenta los pares del alumno que coinciden con los de la clave.
     *
     * @param criterion trae {@code pairs}, cada uno con {@code left} y {@code right}
     * @param response  trae {@code pairs} con la misma forma
     * @return pares acertados sobre pares de la clave, de 0 a 1
     */
    @Override
    public BigDecimal score(final JsonNode criterion, final JsonNode response) {
        final Map<String, String> expected = pairs(criterion);
        if (response == null || !response.isObject() || expected.isEmpty()) {
            return BigDecimal.ZERO;
        }
        final JsonNode given = response.path("pairs");
        if (!given.isArray()) {
            return BigDecimal.ZERO;
        }
        final Set<String> seenLeft = new HashSet<>();
        int hits = 0;
        for (final JsonNode pair : given) {
            final JsonNode left = pair.path("left");
            final JsonNode right = pair.path("right");
            if (!left.isString() || !right.isString() || !seenLeft.add(left.stringValue())) {
                continue;
            }
            if (right.stringValue().equals(expected.get(left.stringValue()))) {
                hits++;
            }
        }
        return BigDecimal.valueOf(hits).divide(BigDecimal.valueOf(expected.size()), FRACTION_PRECISION);
    }

    /**
     * Los pares de la clave, de izquierdo a derecho.
     *
     * @param criterion la clave, con {@code left} unico por par (lo valida HU12)
     * @return el mapa de pares, vacio si la clave no trae ninguno
     */
    private static Map<String, String> pairs(final JsonNode criterion) {
        final Map<String, String> expected = new HashMap<>();
        for (final JsonNode pair : criterion.path("pairs")) {
            expected.putIfAbsent(pair.path("left").asText(""), pair.path("right").asText(""));
        }
        return expected;
    }
}
