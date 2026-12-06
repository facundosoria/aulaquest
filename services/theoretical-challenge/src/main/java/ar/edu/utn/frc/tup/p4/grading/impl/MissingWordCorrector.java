package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.grading.Corrector;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.math.MathContext;

/**
 * Corrige palabra perdida (HU41): puntaje parcial, proporcional a los huecos
 * acertados sobre el total de huecos de {@code criterion.gaps} (HU37).
 *
 * <p>Cada hueco se corrige de forma independiente y 1:1 contra su entrada del
 * criterion: un hueco sin contestar (ausente o {@code null} en
 * {@code selected_indexes}) no acierta, pero tampoco anula los huecos que si
 * tienen respuesta (CA8 de HU32).</p>
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class MissingWordCorrector implements Corrector {

    /** Precision de la fraccion; el redondeo a 2 decimales se hace sobre los puntos. */
    private static final MathContext FRACTION_PRECISION = MathContext.DECIMAL64;

    /**
     * El tipo que corrige esta implementacion.
     *
     * @return el {@link ItemType} soportado
     */
    @Override
    public ItemType supportedType() {
        return ItemType.MISSING_WORD;
    }

    /**
     * Cuenta los huecos donde el alumno eligio la opcion correcta.
     *
     * @param criterion trae {@code gaps}, cada uno con {@code correct_index}
     * @param response  trae {@code selected_indexes}, un indice por hueco, mismo orden que el criterion;
     *                  un hueco sin contestar puede venir ausente o en {@code null}
     * @return huecos acertados sobre huecos totales, de 0 a 1
     */
    @Override
    public BigDecimal score(final JsonNode criterion, final JsonNode response) {
        final JsonNode gaps = criterion.path("gaps");
        if (!gaps.isArray() || gaps.isEmpty()) {
            return BigDecimal.ZERO;
        }
        if (response == null || !response.isObject()) {
            return BigDecimal.ZERO;
        }

        // La respuesta del borrador ya esta normalizada a snake_case.
        final JsonNode selected = response.path("selected_indexes");
        if (!selected.isArray()) {
            return BigDecimal.ZERO;
        }

        int hits = 0;
        for (int i = 0; i < gaps.size(); i++) {
            final JsonNode correctIndex = gaps.get(i).path("correct_index");
            final JsonNode chosen = selected.path(i);
            if (chosen.canConvertToInt() && correctIndex.canConvertToInt() && chosen.asInt() == correctIndex.asInt()) {
                hits++;
            }
        }
        return BigDecimal.valueOf(hits).divide(BigDecimal.valueOf(gaps.size()), FRACTION_PRECISION);
    }
}
