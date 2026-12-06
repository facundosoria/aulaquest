package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.grading.Corrector;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;

/**
 * Corrige arrastrar y soltar sobre imagen (HU39): puntaje parcial, igual que
 * {@link DragAndDropMarkersCorrector}, pero la zona de un match puede ser
 * un punto o un poligono (Taiga: "Corrector para sobre imagen: comparacion
 * de posicion o poligono con tolerancia, sin resolver la URL").
 *
 * <p><strong>Sin resolver la URL:</strong> este corrector recibe solo
 * {@code criterion}, que nunca incluye {@code image_url} (esa clave vive
 * exclusivamente en el {@code payload}, ver
 * {@link ar.edu.utn.frc.tup.p4.validation.impl.DragAndDropImagePayloadValidator}).
 * No hay ninguna referencia a la imagen que este corrector pueda resolver
 * aunque quisiera.</p>
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class DragAndDropImageCorrector implements Corrector {

    /**
     * El tipo que corrige esta implementacion.
     *
     * @return {@link ItemType#DRAG_AND_DROP_IMAGE}
     */
    @Override
    public ItemType supportedType() {
        return ItemType.DRAG_AND_DROP_IMAGE;
    }

    /**
     * @param criterion trae {@code matches}, cada uno con {@code marker_index}, su geometria
     *                  (punto o poligono) y {@code tolerance}
     * @param response  trae {@code drops}, un array de {@code {marker_index, x, y}}
     * @return marcadores acertados sobre marcadores totales, de 0 a 1
     */
    @Override
    public BigDecimal score(final JsonNode criterion, final JsonNode response) {
        return DragAndDropScoring.score(criterion, response);
    }
}
