package com.utn.tpi.roadmap.layout;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.layout.LayoutDocument.Basis;
import com.utn.tpi.roadmap.layout.LayoutDocument.Edge;
import com.utn.tpi.roadmap.layout.LayoutDocument.Point;
import com.utn.tpi.roadmap.layout.LayoutDocument.Rectangle;
import com.utn.tpi.roadmap.layout.LayoutDocument.Region;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Valida el formato visual; la pertenencia al grafo se comprueba por separado. */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class LayoutDocumentValidator {
    /** Tolerancia para comparación ortogonal entre puntos flotantes. */
    private static final double EPSILON = 1e-4;
    /** Identificador de la relación de prerrequisito. */
    private static final String REQUIRES = "REQUIRES";
    /** Máximo de flechas guardadas. */
    public static final int MAX_EDGES = 500;
    /** Máximo de puntos intermedios por flecha. */
    private static final int MAX_WAYPOINTS = 24;
    /** Tipos de extremos del editor. */
    private static final Set<String> TYPES = Set.of("node", "section");
    /** Lados de conexión del editor. */
    private static final Set<String> SIDES = Set.of("left", "right", "top", "bottom");

    /** Comprueba estructura, identidad y geometría antes de guardar.
     * @param document documento enviado
     */
    public void validate(LayoutDocument document) {
        if (document == null || document.regions() == null || document.edges() == null
                || document.edges().size() > MAX_EDGES) {
            invalid("document", "estructura o cantidad de flechas inválida");
        }
        Set<UUID> regions = new HashSet<>();
        for (Region region : document.regions()) {
            if (region == null || region.regionId() == null || !regions.add(region.regionId())
                    || !finite(region.offsetX()) || !finite(region.offsetY())) {
                invalid("regions", "región duplicada o desplazamiento inválido");
            }
        }
        Set<String> keys = new HashSet<>();
        for (Edge edge : document.edges()) {
            validateEdge(edge, keys);
        }
    }

    private void validateEdge(Edge edge, Set<String> keys) {
        if (edge == null || edge.key() == null) {
            invalid("edges", "flecha o clave nula");
        }
        if (!keys.add(edge.key())) {
            invalid(edge.key(), "clave duplicada");
        }
        String key = edge.key();
        if (edge.sourceType() == null || !TYPES.contains(edge.sourceType())
                || edge.targetType() == null || !TYPES.contains(edge.targetType())
                || edge.sourceId() == null || edge.targetId() == null
                || edge.kind() == null || !validKind(edge.kind())
                || (REQUIRES.equals(edge.kind()) != (edge.relationId() == null))
                || !key.equals(canonicalKey(edge))) {
            invalid(key, "identidad de flecha inválida");
        }
        if (edge.sourceSide() == null || !SIDES.contains(edge.sourceSide())
                || edge.targetSide() == null || !SIDES.contains(edge.targetSide())
                || edge.waypoints() == null || edge.waypoints().size() > MAX_WAYPOINTS
                || !validPoint(edge.start()) || !validPoint(edge.end()) || !validBasis(edge.basis())) {
            invalid(key, "geometría o lados inválidos");
        }
        Point previous = edge.start();
        for (Point point : edge.waypoints()) {
            if (!validPoint(point) || !orthogonal(previous, point)) {
                invalid(key, "punto inválido o tramo no ortogonal");
            }
            previous = point;
        }
        if (!orthogonal(previous, edge.end())) {
            invalid(key, "tramo final no ortogonal");
        }
    }

    private static boolean validKind(String kind) {
        try {
            RelationType.valueOf(kind);
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static String canonicalKey(Edge edge) {
        if (REQUIRES.equals(edge.kind())) {
            if (edge.relationId() != null) {
                return "";
            }
            return LayoutKeys.requires(edge.sourceType(), edge.sourceId(), edge.targetType(), edge.targetId());
        }
        return edge.relationId() == null ? "" : LayoutKeys.relation(edge.kind(), edge.relationId());
    }

    private static boolean validBasis(Basis basis) {
        return basis != null && validRectangle(basis.source()) && validRectangle(basis.target());
    }

    private static boolean validRectangle(Rectangle rect) {
        return rect != null && finite(rect.x()) && finite(rect.y()) && finite(rect.width())
                && finite(rect.height()) && rect.width() >= 0 && rect.height() >= 0;
    }

    private static boolean validPoint(Point point) {
        return point != null && finite(point.x()) && finite(point.y());
    }

    private static boolean finite(Double value) {
        return value != null && Double.isFinite(value);
    }

    private static boolean orthogonal(Point from, Point to) {
        return Math.abs(from.x() - to.x()) < EPSILON || Math.abs(from.y() - to.y()) < EPSILON;
    }

    private static void invalid(String key, String detail) {
        throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "layout.invalid", key, detail);
    }
}
