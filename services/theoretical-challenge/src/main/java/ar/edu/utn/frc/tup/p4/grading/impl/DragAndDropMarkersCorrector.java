package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.grading.Corrector;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;

/**
 * Corrige arrastrar y soltar marcadores (HU39): puntaje parcial, proporcional
 * a los marcadores que el alumno solto dentro de la tolerancia de su zona
 * correcta, comparando posiciones puntuales (Taiga: "Corrector para
 * marcadores: comparacion de posicion puntual con tolerancia").
 *
 * <p>La correccion en si vive en {@link DragAndDropScoring}, compartida con
 * {@link DragAndDropImageCorrector}: la clave ({@code criterion.matches}) es
 * autocontenida, con la geometria y la tolerancia de cada zona, no solo su
 * id, porque este corrector nunca recibe el {@code payload} (ver Javadoc de
 * {@link Corrector}). Es la misma duplicacion deliberada que usa emparejar
 * (HU12) entre {@code payload.left/right} y {@code criterion.pairs}.</p>
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class DragAndDropMarkersCorrector implements Corrector {

    /**
     * El tipo que corrige esta implementacion.
     *
     * @return {@link ItemType#DRAG_AND_DROP_MARKERS}
     */
    @Override
    public ItemType supportedType() {
        return ItemType.DRAG_AND_DROP_MARKERS;
    }

    /**
     * @param criterion trae {@code matches}, cada uno con {@code marker_index}, la geometria
     *                  puntual de su zona y {@code tolerance}
     * @param response  trae {@code drops}, un array de {@code {marker_index, x, y}}
     * @return marcadores acertados sobre marcadores totales, de 0 a 1
     */
    @Override
    public BigDecimal score(final JsonNode criterion, final JsonNode response) {
        return DragAndDropScoring.score(criterion, response);
    }
}
