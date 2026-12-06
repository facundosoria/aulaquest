package ar.edu.utn.frc.tup.p4.grading.impl;

import ar.edu.utn.frc.tup.p4.validation.impl.DragAndDropGeometry;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.HashMap;
import java.util.Map;

/**
 * La correccion real de arrastrar y soltar por coordenadas (HU39), compartida
 * por {@link DragAndDropMarkersCorrector} y {@link DragAndDropImageCorrector}:
 * la unica diferencia entre los dos tipos es la forma de las zonas que
 * {@link DragAndDropGeometry#isWithinTolerance(JsonNode, double, double)} ya
 * sabe distinguir (punto o poligono), asi que no hay logica de correccion
 * propia que escribir dos veces.
 */
final class DragAndDropScoring {

    /** Precision de la fraccion; el redondeo a 2 decimales se hace sobre los puntos. */
    private static final MathContext FRACTION_PRECISION = MathContext.DECIMAL64;

    private DragAndDropScoring() {
    }

    /**
     * Cuenta los marcadores soltados dentro de la tolerancia de su zona correcta.
     *
     * <p>Valida primero que la cantidad de elementos respondidos coincida con
     * la cantidad de zonas de la clave: una respuesta con mas o menos drops
     * que matches esta mal formada y no se corrige, en vez de emparejar
     * indices al azar (HU39, validar cantidad de elementos antes de corregir).</p>
     *
     * @param criterion trae {@code matches}, cada uno con {@code marker_index}, su geometria
     *                  (punto o poligono) y {@code tolerance}
     * @param response  trae {@code drops}, un array de {@code {marker_index, x, y}}
     * @return marcadores acertados sobre marcadores totales, de 0 a 1
     */
    static BigDecimal score(final JsonNode criterion, final JsonNode response) {
        final JsonNode matches = criterion.path("matches");
        if (!matches.isArray() || matches.isEmpty()) {
            return BigDecimal.ZERO;
        }
        if (response == null || !response.isObject()) {
            return BigDecimal.ZERO;
        }
        final JsonNode drops = response.path("drops");
        if (!drops.isArray() || drops.size() != matches.size()) {
            return BigDecimal.ZERO;
        }

        final Map<Integer, JsonNode> dropsByMarker = dropsByMarkerIndex(drops);
        int hits = 0;
        for (final JsonNode match : matches) {
            final JsonNode drop = dropsByMarker.get(match.path("marker_index").asInt(-1));
            if (drop != null && drop.path("x").isNumber() && drop.path("y").isNumber()
                    && DragAndDropGeometry.isWithinTolerance(match, drop.path("x").asDouble(), drop.path("y").asDouble())) {
                hits++;
            }
        }
        return BigDecimal.valueOf(hits).divide(BigDecimal.valueOf(matches.size()), FRACTION_PRECISION);
    }

    /**
     * Indexa los drops del alumno por el marcador que arrastraron.
     *
     * @param drops los drops del alumno
     * @return los drops por {@code marker_index}; un drop repetido conserva el primero
     */
    private static Map<Integer, JsonNode> dropsByMarkerIndex(final JsonNode drops) {
        final Map<Integer, JsonNode> byMarker = new HashMap<>();
        for (final JsonNode drop : drops) {
            final JsonNode markerIndex = drop.path("marker_index");
            if (markerIndex.canConvertToInt()) {
                byMarker.putIfAbsent(markerIndex.asInt(), drop);
            }
        }
        return byMarker;
    }
}
