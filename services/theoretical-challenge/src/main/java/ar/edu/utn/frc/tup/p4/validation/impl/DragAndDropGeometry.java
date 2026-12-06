package ar.edu.utn.frc.tup.p4.validation.impl;

import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Geometria de arrastrar y soltar (HU39): coordenadas puntuales y poligonos
 * de las zonas de destino de {@code DRAG_AND_DROP_MARKERS} y
 * {@code DRAG_AND_DROP_IMAGE}, compartida entre los {@code PayloadValidator}
 * (forma valida al alta) y los {@code Corrector} de {@code grading.impl}
 * (distancia real al corregir).
 *
 * <p>Puramente geometrica y sin llamadas externas: ni siquiera para el tipo
 * sobre imagen intenta resolver o descargar nada (Regla de la Frontera /
 * proteccion SSRF de HU39).</p>
 */
public final class DragAndDropGeometry {

    /** Zona de destino por coordenadas puntuales. */
    public static final String SHAPE_POINT = "point";

    /** Zona de destino por poligono. */
    public static final String SHAPE_POLYGON = "polygon";

    /** Limite razonable de un lienzo o imagen, en px; descarta coordenadas corruptas. */
    private static final double MAX_COORDINATE = 20_000;

    /** Un poligono necesita al menos un triangulo para encerrar un area. */
    private static final int MIN_POLYGON_POINTS = 3;

    /** El campo de un poligono con sus vertices. */
    private static final String POINTS_FIELD = "points";

    private DragAndDropGeometry() {
    }

    /**
     * Si el nodo es un numero dentro del rango valido de un lienzo.
     *
     * @param value el nodo a revisar, nunca {@code null} (usar {@link JsonNode#path(String)})
     * @return true si es una coordenada valida
     */
    public static boolean isValidCoordinate(final JsonNode value) {
        return value.isNumber() && value.asDouble() >= 0 && value.asDouble() <= MAX_COORDINATE;
    }

    /**
     * Si el nodo trae {@code x} e {@code y} validos.
     *
     * @param node un objeto con {@code x} e {@code y}
     * @return true si ambas coordenadas son validas
     */
    public static boolean isValidPointShape(final JsonNode node) {
        return isValidCoordinate(node.path("x")) && isValidCoordinate(node.path("y"));
    }

    /**
     * Si el nodo trae {@code points}, un array de al menos
     * {@value #MIN_POLYGON_POINTS} puntos, todos validos.
     *
     * @param node un objeto con {@code points}
     * @return true si el poligono tiene forma valida
     */
    public static boolean isValidPolygonShape(final JsonNode node) {
        final JsonNode points = node.path(POINTS_FIELD);
        if (!points.isArray() || points.size() < MIN_POLYGON_POINTS) {
            return false;
        }
        for (final JsonNode point : points) {
            if (!point.isObject() || !isValidPointShape(point)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Si dos nodos describen exactamente la misma geometria: mismo
     * {@code shape} y mismas coordenadas (HU39, consistencia entre la zona
     * del payload y el match del criterion que la referencia).
     *
     * @param a una geometria (zona de payload o match de criterion)
     * @param b la otra
     * @return true si describen el mismo punto o el mismo poligono
     */
    public static boolean sameGeometry(final JsonNode a, final JsonNode b) {
        final String shapeA = a.path("shape").asText("");
        if (!shapeA.equals(b.path("shape").asText(""))) {
            return false;
        }
        if (SHAPE_POINT.equals(shapeA)) {
            return a.path("x").asDouble() == b.path("x").asDouble() && a.path("y").asDouble() == b.path("y").asDouble();
        }
        return SHAPE_POLYGON.equals(shapeA) && samePoints(a.path(POINTS_FIELD), b.path(POINTS_FIELD));
    }

    /**
     * Si un punto entregado por el alumno cae dentro de la zona de un match,
     * con su margen de tolerancia (HU39, HU41).
     *
     * <p>Un punto se acepta por distancia euclidea al centro de la zona; un
     * poligono, por estar adentro o a una distancia del borde menor o igual
     * a la tolerancia.</p>
     *
     * @param match un objeto con {@code shape}, la geometria propia de ese shape y {@code tolerance}
     * @param dropX la coordenada X entregada por el alumno
     * @param dropY la coordenada Y entregada por el alumno
     * @return true si el punto entregado esta dentro de la tolerancia de la zona
     */
    public static boolean isWithinTolerance(final JsonNode match, final double dropX, final double dropY) {
        final double tolerance = match.path("tolerance").asDouble(0);
        if (SHAPE_POLYGON.equals(match.path("shape").asText(""))) {
            final List<double[]> vertices = points(match.path(POINTS_FIELD));
            return containsPoint(vertices, dropX, dropY) || distanceToPolygon(vertices, dropX, dropY) <= tolerance;
        }
        return distance(match.path("x").asDouble(), match.path("y").asDouble(), dropX, dropY) <= tolerance;
    }

    private static boolean samePoints(final JsonNode pointsA, final JsonNode pointsB) {
        if (!pointsA.isArray() || !pointsB.isArray() || pointsA.size() != pointsB.size()) {
            return false;
        }
        for (int i = 0; i < pointsA.size(); i++) {
            final JsonNode pa = pointsA.get(i);
            final JsonNode pb = pointsB.get(i);
            if (pa.path("x").asDouble() != pb.path("x").asDouble() || pa.path("y").asDouble() != pb.path("y").asDouble()) {
                return false;
            }
        }
        return true;
    }

    private static List<double[]> points(final JsonNode pointsNode) {
        final List<double[]> vertices = new ArrayList<>();
        for (final JsonNode point : pointsNode) {
            vertices.add(new double[] {point.path("x").asDouble(), point.path("y").asDouble()});
        }
        return vertices;
    }

    private static double distance(final double x1, final double y1, final double x2, final double y2) {
        return Math.hypot(x2 - x1, y2 - y1);
    }

    /**
     * Algoritmo del rayo (ray casting): si el punto esta adentro del poligono.
     *
     * @param vertices los vertices del poligono, en orden
     * @param x        la coordenada X del punto
     * @param y        la coordenada Y del punto
     * @return true si el punto esta adentro
     */
    private static boolean containsPoint(final List<double[]> vertices, final double x, final double y) {
        boolean inside = false;
        for (int i = 0, j = vertices.size() - 1; i < vertices.size(); j = i++) {
            final double[] vi = vertices.get(i);
            final double[] vj = vertices.get(j);
            final boolean crosses = (vi[1] > y) != (vj[1] > y);
            if (crosses && x < (vj[0] - vi[0]) * (y - vi[1]) / (vj[1] - vi[1]) + vi[0]) {
                inside = !inside;
            }
        }
        return inside;
    }

    /**
     * La menor distancia del punto a cualquiera de los lados del poligono.
     *
     * @param vertices los vertices del poligono, en orden
     * @param x        la coordenada X del punto
     * @param y        la coordenada Y del punto
     * @return la distancia minima al borde
     */
    private static double distanceToPolygon(final List<double[]> vertices, final double x, final double y) {
        double min = Double.MAX_VALUE;
        for (int i = 0, j = vertices.size() - 1; i < vertices.size(); j = i++) {
            min = Math.min(min, distanceToSegment(vertices.get(j), vertices.get(i), x, y));
        }
        return min;
    }

    private static double distanceToSegment(final double[] a, final double[] b, final double x, final double y) {
        final double dx = b[0] - a[0];
        final double dy = b[1] - a[1];
        final double lengthSquared = dx * dx + dy * dy;
        if (lengthSquared == 0) {
            return distance(a[0], a[1], x, y);
        }
        final double t = Math.max(0, Math.min(1, ((x - a[0]) * dx + (y - a[1]) * dy) / lengthSquared));
        return distance(a[0] + t * dx, a[1] + t * dy, x, y);
    }
}
