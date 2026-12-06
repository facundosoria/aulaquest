package com.utn.tpi.roadmap.graph.sync;

import com.utn.tpi.roadmap.graph.sync.GraphCounts.Membership;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compares the counts expected from Postgres against what Neo4j holds. Messages
 * are the operator-facing output of the reconciliation job, so their shape matters.
 */
class RoadmapComparisonTest {

    private static final UUID ROADMAP = UUID.randomUUID();

    private static final UUID SECTION_1 = new UUID(0, 1);

    private static final UUID SECTION_2 = new UUID(0, 2);

    private static final UUID NODE_1 = new UUID(1, 1);

    private static final UUID NODE_2 = new UUID(1, 2);

    private static GraphCounts counts(Set<UUID> sections, Set<UUID> nodes, long rules, long relations,
                                      long flat, long subsections, Set<Membership> memberships) {
        return new GraphCounts(sections, nodes, rules, relations, flat, subsections, memberships);
    }

    private static GraphCounts baseline() {
        return counts(Set.of(SECTION_1), Set.of(NODE_1), 1, 2, 3, 0, Set.of(new Membership(SECTION_1, NODE_1)));
    }

    @Test
    @DisplayName("identical counts match and report no differences")
    void identicalCountsMatch() {
        RoadmapComparison comparison = new RoadmapComparison(ROADMAP, baseline(), baseline());

        assertTrue(comparison.matches());
        assertEquals(List.of(), comparison.differences());
    }

    @Test
    @DisplayName("missing and extra ids are listed separately")
    void reportsMissingAndExtraIds() {
        GraphCounts expected = counts(Set.of(SECTION_1, SECTION_2), Set.of(NODE_1), 1, 2, 3, 0, Set.of());
        GraphCounts actual = counts(Set.of(SECTION_1), Set.of(NODE_1, NODE_2), 1, 2, 3, 0, Set.of());

        List<String> differences = new RoadmapComparison(ROADMAP, expected, actual).differences();

        assertEquals(List.of("faltan unidades: " + SECTION_2, "sobran nodos: " + NODE_2), differences);
    }

    @Test
    @DisplayName("count mismatches state both the expected and the found number")
    void reportsCountMismatches() {
        GraphCounts expected = counts(Set.of(), Set.of(), 4, 5, 6, 7, Set.of());
        GraphCounts actual = counts(Set.of(), Set.of(), 1, 1, 1, 1, Set.of());

        List<String> differences = new RoadmapComparison(ROADMAP, expected, actual).differences();

        assertEquals(List.of(
                "grupos de reglas: se esperaban 4 y hay 1",
                "relaciones con tipo: se esperaban 5 y hay 1",
                "zonas dentro de su unidad: se esperaban 7 y hay 1",
                "aristas planas: se esperaban 6 y hay 1"), differences);
    }

    @Test
    @DisplayName("a node moved to another unit is caught even though ids and counts are equal")
    void detectsMovedNode() {
        GraphCounts expected = counts(Set.of(SECTION_1, SECTION_2), Set.of(NODE_1), 0, 0, 0, 0,
                Set.of(new Membership(SECTION_1, NODE_1)));
        GraphCounts actual = counts(Set.of(SECTION_1, SECTION_2), Set.of(NODE_1), 0, 0, 0, 0,
                Set.of(new Membership(SECTION_2, NODE_1)));

        RoadmapComparison comparison = new RoadmapComparison(ROADMAP, expected, actual);

        assertFalse(comparison.matches());
        assertEquals(List.of(
                "nodos fuera de su unidad: " + NODE_1 + "@" + SECTION_1,
                "nodos en otra unidad: " + NODE_1 + "@" + SECTION_2), comparison.differences());
    }
}
