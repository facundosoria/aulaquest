package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.validation.PayloadValidator;
import tools.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Valida arrastrar y soltar marcadores (HU39): {@code payload.markers} trae
 * los elementos para arrastrar, {@code payload.zones} las zonas de destino
 * por coordenadas puntuales, y {@code criterion.matches} empareja cada
 * marcador con su zona correcta.
 *
 * <p>A diferencia de {@link ItemType#DRAG_AND_DROP_IMAGE}, las zonas de
 * este tipo son siempre puntos: no hay imagen de fondo sobre la que trazar
 * un poligono.</p>
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class DragAndDropMarkersPayloadValidator implements PayloadValidator {

    /**
     * El tipo que valida esta clase.
     *
     * @return {@link ItemType#DRAG_AND_DROP_MARKERS}
     */
    @Override
    public ItemType supportedType() {
        return ItemType.DRAG_AND_DROP_MARKERS;
    }

    /**
     * Valida los marcadores y las zonas puntuales del payload, y los matches del criterion.
     *
     * @param payload  debe traer {@code markers} (array de texto, al menos uno) y {@code zones}
     *                 (array de objetos {@code {id, shape: "point", x, y}})
     * @param criterion debe traer {@code matches}, un array de objetos
     *                 {@code {marker_index, zone_id, shape: "point", x, y, tolerance}}
     * @return los problemas encontrados, vacio si es valido
     */
    @Override
    public List<PayloadViolation> validate(final JsonNode payload, final JsonNode criterion) {
        return DragAndDropZones.validate(payload, criterion, false);
    }
}
