package ar.edu.utn.frc.tup.p4.validation.impl;

import ar.edu.utn.frc.tup.p4.models.PayloadViolation;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Valida marcadores y zonas de destino (HU39): compartido por
 * {@code DRAG_AND_DROP_MARKERS} y {@code DRAG_AND_DROP_IMAGE}, los dos
 * tipos cuyo payload es una lista de marcadores para arrastrar y una lista
 * de zonas por coordenadas, y cuyo criterion empareja cada marcador con su
 * zona correcta ({@code matches}), igual que emparejar (HU12) pero con
 * geometria en vez de texto.
 *
 * <p>{@code allowPolygon} es la unica diferencia real entre los dos tipos:
 * sobre imagen admite zonas por poligono ademas de por punto, marcadores
 * solo por punto (ver Taiga: "Corrector para marcadores: posicion puntual"
 * vs. "Corrector para sobre imagen: posicion o poligono").</p>
 */
final class DragAndDropZones {

    /** Cantidad minima de marcadores y de zonas para que haya algo que arrastrar. */
    private static final int MIN_ELEMENTS = 1;

    /** El campo que senalan las violaciones de zonas del payload. */
    private static final String ZONES_FIELD = "payload.zones";

    /** El campo que senalan las violaciones de matches del criterion. */
    private static final String MATCHES_FIELD = "criterion.matches";

    private DragAndDropZones() {
    }

    /**
     * Valida los marcadores y las zonas del payload, y los matches del criterion.
     *
     * @param payload     debe traer {@code markers} (array de texto, al menos uno) y
     *                    {@code zones} (array de objetos {@code {id, shape, ...geometria}})
     * @param criterion   debe traer {@code matches}, un array de objetos
     *                    {@code {marker_index, zone_id, tolerance, shape, ...geometria}}
     * @param allowPolygon si las zonas y los matches pueden ser poligonos ademas de puntos
     * @return los problemas encontrados, vacio si es valido
     */
    static List<PayloadViolation> validate(final JsonNode payload, final JsonNode criterion, final boolean allowPolygon) {
        final List<PayloadViolation> violations = new ArrayList<>();

        final JsonNode markersNode = payload.path("markers");
        final List<String> markers = JsonArrays.textValuesOf(markersNode);
        if (markers.size() < MIN_ELEMENTS) {
            violations.add(new PayloadViolation("payload.markers", "item.payload.drag_and_drop.markers_min_size"));
        }

        if (!JsonArrays.isTextArray(markersNode)) {
            violations.add(new PayloadViolation("payload.markers", "item.payload.drag_and_drop.markers_must_be_text"));
        }

        final JsonNode zones = payload.path("zones");
        if (!zones.isArray() || zones.size() < MIN_ELEMENTS) {
            violations.add(new PayloadViolation(ZONES_FIELD, "item.payload.drag_and_drop.zones_min_size"));
            return violations;
        }
        zoneViolations(zones, allowPolygon, violations);

        final JsonNode matches = criterion.path("matches");
        if (!matches.isArray() || matches.size() < MIN_ELEMENTS) {
            violations.add(new PayloadViolation(MATCHES_FIELD, "item.criterion.drag_and_drop.matches_min_size"));
            return violations;
        }
        violations.addAll(matchViolations(matches, markers.size(), zones, allowPolygon));
        return violations;
    }

    /**
     * Valida cada zona: id no vacio y unico, shape soportado y geometria valida.
     *
     * @param zones        las zonas declaradas en el payload
     * @param allowPolygon si el shape {@code polygon} esta permitido
     * @param violations   la lista donde acumular los problemas encontrados
     */
    private static void zoneViolations(final JsonNode zones, final boolean allowPolygon,
                                                final List<PayloadViolation> violations) {
        final Set<String> ids = new HashSet<>();
        boolean hasBlankId = false;
        boolean hasDuplicateId = false;
        boolean hasUnsupportedShape = false;
        boolean hasInvalidGeometry = false;
        for (final JsonNode zone : zones) {
            final String id = zone.path("id").asText("");
            if (id.isBlank()) {
                hasBlankId = true;
            } else if (!ids.add(id)) {
                hasDuplicateId = true;
            }
            if (!isSupportedShape(zone, allowPolygon)) {
                hasUnsupportedShape = true;
            } else if (!hasValidGeometry(zone)) {
                hasInvalidGeometry = true;
            }
        }
        if (hasBlankId) {
            violations.add(new PayloadViolation(ZONES_FIELD, "item.payload.drag_and_drop.zone_id_required"));
        }
        if (hasDuplicateId) {
            violations.add(new PayloadViolation(ZONES_FIELD, "item.payload.drag_and_drop.duplicate_zone_id"));
        }
        if (hasUnsupportedShape) {
            violations.add(new PayloadViolation(ZONES_FIELD, "item.payload.drag_and_drop.zone_shape_not_supported"));
        }
        if (hasInvalidGeometry) {
            violations.add(new PayloadViolation(ZONES_FIELD, "item.payload.drag_and_drop.invalid_coordinates"));
        }
    }

    /**
     * Valida cada match: referencia un marcador y una zona que existen, sin
     * repetir ninguno de los dos, con tolerancia no negativa y con la misma
     * geometria que la zona que referencia.
     *
     * <p>Acumula un booleano por chequeo en vez de tirar la primera vez que
     * encuentra un problema: agrupar por categoria (ver Javadoc de
     * {@link MatchingPayloadValidator#validate}) obliga a mirar los matches
     * completos antes de decidir que violaciones reportar, y hacerlo con un
     * solo {@code boolean} por variable en vez de una clase acumuladora
     * superaba el umbral de complejidad cognitiva de PMD.</p>
     *
     * @param matches      los matches declarados en el criterion
     * @param markerCount  la cantidad de marcadores del payload
     * @param zones        las zonas del payload, para comparar geometria
     * @param allowPolygon si el shape {@code polygon} esta permitido
     * @return los problemas encontrados en los matches
     */
    private static List<PayloadViolation> matchViolations(final JsonNode matches, final int markerCount,
            final JsonNode zones, final boolean allowPolygon) {
        final MatchAccumulator flags = new MatchAccumulator();
        for (final JsonNode match : matches) {
            checkMarkerIndex(match, markerCount, flags);
            checkZoneReference(match, zones, allowPolygon, flags);
            checkTolerance(match, flags);
        }
        final List<PayloadViolation> violations = flags.toViolations();
        if (!flags.unknownMarkerIndex && !flags.duplicateMarkerIndex && flags.seenMarkerIndexes.size() != markerCount) {
            violations.add(new PayloadViolation(MATCHES_FIELD, "item.criterion.drag_and_drop.incomplete_markers"));
        }
        return violations;
    }

    private static void checkMarkerIndex(final JsonNode match, final int markerCount, final MatchAccumulator flags) {
        final JsonNode markerIndex = match.path("marker_index");
        if (!markerIndex.isIntegralNumber() || !markerIndex.canConvertToInt()
                || markerIndex.asInt() < 0 || markerIndex.asInt() >= markerCount) {
            flags.unknownMarkerIndex = true;
        } else if (!flags.seenMarkerIndexes.add(markerIndex.asInt())) {
            flags.duplicateMarkerIndex = true;
        }
    }

    private static void checkZoneReference(final JsonNode match, final JsonNode zones, final boolean allowPolygon,
            final MatchAccumulator flags) {
        final String zoneId = match.path("zone_id").asText("");
        final JsonNode zone = zoneById(zones, zoneId);
        if (zone == null) {
            flags.unknownZoneId = true;
        } else if (!flags.seenZoneIds.add(zoneId)) {
            flags.duplicateZoneId = true;
        } else if (!isSupportedShape(match, allowPolygon) || !hasValidGeometry(match)) {
            flags.geometryMismatch = true;
        } else if (hasValidGeometry(zone) && !DragAndDropGeometry.sameGeometry(match, zone)) {
            // HU90 (H-03): una zona con coordenadas que no son numeros ya se informa en payload.zones;
            // compararla leeria esas coordenadas como double y terminaria en 500.
            flags.geometryMismatch = true;
        }
    }

    private static void checkTolerance(final JsonNode match, final MatchAccumulator flags) {
        final JsonNode tolerance = match.path("tolerance");
        if (!JsonNumbers.isFinite(tolerance) || tolerance.asDouble() < 0) {
            flags.invalidTolerance = true;
        }
    }

    private static JsonNode zoneById(final JsonNode zones, final String zoneId) {
        for (final JsonNode zone : zones) {
            if (zone.path("id").asText("").equals(zoneId)) {
                return zone;
            }
        }
        return null;
    }

    /** Un booleano por categoria de problema encontrado entre todos los matches, mas los ids ya vistos. */
    private static final class MatchAccumulator {
        /** Los {@code marker_index} ya vistos, para detectar repetidos. */
        private final Set<Integer> seenMarkerIndexes = new HashSet<>();
        /** Los {@code zone_id} ya vistos, para detectar repetidos. */
        private final Set<String> seenZoneIds = new HashSet<>();
        /** Si algun match referencia un marcador que no existe. */
        private boolean unknownMarkerIndex;
        /** Si algun {@code marker_index} se repite entre matches. */
        private boolean duplicateMarkerIndex;
        /** Si algun match referencia una zona que no existe. */
        private boolean unknownZoneId;
        /** Si algun {@code zone_id} se repite entre matches. */
        private boolean duplicateZoneId;
        /** Si algun match trae una tolerancia ausente o negativa. */
        private boolean invalidTolerance;
        /** Si algun match tiene una geometria distinta a la de la zona que referencia. */
        private boolean geometryMismatch;

        private List<PayloadViolation> toViolations() {
            final List<PayloadViolation> violations = new ArrayList<>();
            if (unknownMarkerIndex) {
                violations.add(new PayloadViolation(MATCHES_FIELD, "item.criterion.drag_and_drop.unknown_marker_index"));
            }
            if (duplicateMarkerIndex) {
                violations.add(new PayloadViolation(MATCHES_FIELD, "item.criterion.drag_and_drop.duplicate_marker_index"));
            }
            if (unknownZoneId) {
                violations.add(new PayloadViolation(MATCHES_FIELD, "item.criterion.drag_and_drop.unknown_zone_id"));
            }
            if (duplicateZoneId) {
                violations.add(new PayloadViolation(MATCHES_FIELD, "item.criterion.drag_and_drop.duplicate_zone_reference"));
            }
            if (invalidTolerance) {
                violations.add(new PayloadViolation(MATCHES_FIELD, "item.criterion.drag_and_drop.tolerance_negative"));
            }
            if (geometryMismatch) {
                violations.add(new PayloadViolation(MATCHES_FIELD, "item.criterion.drag_and_drop.geometry_mismatch"));
            }
            return violations;
        }
    }

    private static boolean isSupportedShape(final JsonNode geometry, final boolean allowPolygon) {
        final String shape = geometry.path("shape").asText("");
        return DragAndDropGeometry.SHAPE_POINT.equals(shape) || (allowPolygon && DragAndDropGeometry.SHAPE_POLYGON.equals(shape));
    }

    private static boolean hasValidGeometry(final JsonNode geometry) {
        final String shape = geometry.path("shape").asText("");
        if (DragAndDropGeometry.SHAPE_POLYGON.equals(shape)) {
            return DragAndDropGeometry.isValidPolygonShape(geometry);
        }
        return DragAndDropGeometry.isValidPointShape(geometry);
    }
}
