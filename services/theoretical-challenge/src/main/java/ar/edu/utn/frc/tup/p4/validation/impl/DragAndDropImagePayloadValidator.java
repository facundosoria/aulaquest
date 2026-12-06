package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import ar.edu.utn.frc.tup.p4.validation.PayloadValidator;
import tools.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Valida arrastrar y soltar sobre imagen (HU39): igual que
 * {@link ItemType#DRAG_AND_DROP_MARKERS} (marcadores, zonas y matches),
 * mas {@code payload.image_url}, la imagen externa de fondo sobre la que se
 * dibujan las zonas. A diferencia de marcadores, las zonas pueden ser
 * poligonos ademas de puntos.
 *
 * <p><strong>Regla de la Frontera / proteccion SSRF:</strong> {@code image_url}
 * se valida solo como texto, con {@link URI#URI(String)}, que es puro
 * parseo lexico. Este validador nunca abre una conexion, nunca resuelve un
 * DNS y nunca descarga la imagen: si el profesor pega una URL a un recurso
 * interno de la red, este backend jamas la visita.</p>
 */
// Sin estado: el constructor que pide AtLeastOneConstructor lo marca
// UnnecessaryConstructor, y las dos reglas estan activas.
@SuppressWarnings("PMD.AtLeastOneConstructor")
@Component
public class DragAndDropImagePayloadValidator implements PayloadValidator {

    /** Los unicos esquemas que tiene sentido pedirle a un cliente que descargue como imagen. */
    private static final Set<String> ALLOWED_SCHEMES = Set.of("http", "https");

    /**
     * El tipo que valida esta clase.
     *
     * @return {@link ItemType#DRAG_AND_DROP_IMAGE}
     */
    @Override
    public ItemType supportedType() {
        return ItemType.DRAG_AND_DROP_IMAGE;
    }

    /**
     * Valida la URL de la imagen (sin resolverla), los marcadores, las zonas
     * (puntuales o poligonales) del payload y los matches del criterion.
     *
     * @param payload  debe traer {@code image_url} (texto no vacio), {@code markers}
     *                 (array de texto, al menos uno) y {@code zones} (array de objetos
     *                 {@code {id, shape: "point"|"polygon", ...geometria}})
     * @param criterion debe traer {@code matches}, un array de objetos
     *                 {@code {marker_index, zone_id, shape, ...geometria, tolerance}}
     * @return los problemas encontrados, vacio si es valido
     */
    @Override
    public List<PayloadViolation> validate(final JsonNode payload, final JsonNode criterion) {
        final List<PayloadViolation> violations = new ArrayList<>(imageUrlViolations(payload));
        violations.addAll(DragAndDropZones.validate(payload, criterion, true));
        return violations;
    }

    /**
     * Valida que {@code image_url} sea texto no vacio con sintaxis de URI valida,
     * sin resolverla ni conectarse a ella.
     *
     * @param payload debe traer {@code image_url}
     * @return una violacion si falta o esta mal formada, vacio si es valida
     */
    private List<PayloadViolation> imageUrlViolations(final JsonNode payload) {
        final JsonNode imageUrl = payload.path("image_url");
        if (!imageUrl.isString() || imageUrl.asText().isBlank()) {
            return List.of(new PayloadViolation("payload.image_url", "item.payload.drag_and_drop_image.image_url_required"));
        }
        if (!isSyntacticallyValidUrl(imageUrl.asText())) {
            return List.of(new PayloadViolation("payload.image_url", "item.payload.drag_and_drop_image.image_url_invalid"));
        }
        return List.of();
    }

    /**
     * Si el texto tiene sintaxis de URL http(s) valida, sin resolverla.
     *
     * @param text la URL tal como la mando el profesor
     * @return true si el parseo lexico es valido y el esquema es http o https
     */
    private boolean isSyntacticallyValidUrl(final String text) {
        try {
            final URI uri = new URI(text);
            return uri.getScheme() != null && ALLOWED_SCHEMES.contains(uri.getScheme().toLowerCase(Locale.ROOT))
                    && uri.getHost() != null && !uri.getHost().isBlank();
        } catch (URISyntaxException ex) {
            return false;
        }
    }
}
