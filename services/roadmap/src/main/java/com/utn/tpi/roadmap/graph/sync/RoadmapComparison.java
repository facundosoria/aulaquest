package com.utn.tpi.roadmap.graph.sync;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Lo que tendría que haber en Neo4j de un roadmap contra lo que hay (T-18.2).
 *
 * @param roadmapId roadmap comparado
 * @param expected lo que deja el proyector desde la foto de Postgres
 * @param actual lo vigente en Neo4j
 */
public record RoadmapComparison(UUID roadmapId, GraphCounts expected, GraphCounts actual) {

    /**
     * Si las dos bases coinciden en este roadmap.
     *
     * @return true si no hay ninguna diferencia
     */
    public boolean matches() {
        return differences().isEmpty();
    }

    /**
     * Diferencias legibles, para el reporte.
     *
     * @return una línea por diferencia; vacía si coinciden
     */
    public List<String> differences() {
        List<String> found = new ArrayList<>();
        missingAndExtra(found, "unidades", expected.sectionIds(), actual.sectionIds());
        missingAndExtra(found, "nodos", expected.nodeIds(), actual.nodeIds());
        byCount(found, "grupos de reglas", expected.rules(), actual.rules());
        byCount(found, "relaciones con tipo", expected.relations(), actual.relations());
        byCount(found, "zonas dentro de su unidad", expected.subsections(), actual.subsections());
        byCount(found, "aristas planas", expected.flatPrerequisites(), actual.flatPrerequisites());
        memberships(found);
        digest(found);
        return found;
    }

    // Un nodo movido de unidad deja la arista vieja si el proyector no la
    // limpia: los ids y las cantidades no cambian, pero la pertenencia sí.
    private void memberships(List<String> found) {
        List<GraphCounts.Membership> missing = expected.memberships().stream()
                .filter(membership -> !actual.memberships().contains(membership))
                .sorted(RoadmapComparison::byNode).toList();
        List<GraphCounts.Membership> extra = actual.memberships().stream()
                .filter(membership -> !expected.memberships().contains(membership))
                .sorted(RoadmapComparison::byNode).toList();
        if (!missing.isEmpty()) {
            found.add("nodos fuera de su unidad: " + joinedMemberships(missing));
        }
        if (!extra.isEmpty()) {
            found.add("nodos en otra unidad: " + joinedMemberships(extra));
        }
    }

    // La huella cubre lo que los ids y las cantidades no ven: tipo de
    // relación, operador y orden de una regla, propiedades de un nodo o una
    // unidad y tipos ocultos del roadmap.
    private void digest(List<String> found) {
        if (!expected.digest().hash().equals(actual.digest().hash())) {
            found.addAll(expected.digest().differences(actual.digest()));
        }
    }

    private static int byNode(GraphCounts.Membership first, GraphCounts.Membership second) {
        return first.nodeId().compareTo(second.nodeId());
    }

    private static String joinedMemberships(List<GraphCounts.Membership> memberships) {
        return memberships.stream().map(membership -> membership.nodeId() + "@" + membership.sectionId())
                .collect(Collectors.joining(", "));
    }

    private static void missingAndExtra(List<String> found, String what, Set<UUID> expectedIds,
                                        Set<UUID> actualIds) {
        String missing = joinedMinus(expectedIds, actualIds);
        if (!missing.isEmpty()) {
            found.add("faltan " + what + ": " + missing);
        }
        String extra = joinedMinus(actualIds, expectedIds);
        if (!extra.isEmpty()) {
            found.add("sobran " + what + ": " + extra);
        }
    }

    private static void byCount(List<String> found, String what, long expectedCount, long actualCount) {
        if (expectedCount != actualCount) {
            found.add(what + ": se esperaban " + expectedCount + " y hay " + actualCount);
        }
    }

    private static String joinedMinus(Set<UUID> from, Set<UUID> minus) {
        return from.stream().filter(id -> !minus.contains(id)).map(UUID::toString).sorted()
                .collect(Collectors.joining(", "));
    }
}
