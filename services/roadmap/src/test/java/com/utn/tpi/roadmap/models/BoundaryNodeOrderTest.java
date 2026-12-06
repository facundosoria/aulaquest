package com.utn.tpi.roadmap.models;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Orden de una unidad con inicio y fin (HU-64, T-64.1): el inicio primero, el
 * fin último y en el medio los nodos por posición.
 */
@DisplayName("BoundaryNodeOrder")
class BoundaryNodeOrderTest {

    @Test
    void putsTheStartFirstAndTheEndLastAlthoughBothHavePositionZero() {
        List<String> names = sorted(node(NodeType.END, "Felicitaciones", 0), node(NodeType.CONTENT, "Bucles", 2),
                node(NodeType.START, "Bienvenidos", 0), node(NodeType.CONTENT, "Variables", 1));

        assertThat(names).containsExactly("Bienvenidos", "Variables", "Bucles", "Felicitaciones");
    }

    @Test
    void keepsThePositionOrderWhenTheUnitHasNoStartOrEnd() {
        List<String> names = sorted(node(NodeType.EXAM, "Parcial", 3), node(NodeType.CONTENT, "Lectura", 1),
                node(NodeType.THEORETICAL_CHALLENGE, "Quiz", 2));

        assertThat(names).containsExactly("Lectura", "Quiz", "Parcial");
    }

    @Test
    void leavesTheEndLastEvenWhenANodeHasAVeryHighPosition() {
        List<String> names = sorted(node(NodeType.END, "Felicitaciones", 0),
                node(NodeType.CONTENT, "Anexo", Integer.MAX_VALUE));

        assertThat(names).containsExactly("Anexo", "Felicitaciones");
    }

    @Test
    void placesAStartAloneBeforeTheFirstNode() {
        List<String> names = sorted(node(NodeType.CONTENT, "Variables", 1), node(NodeType.START, "Bienvenidos", 0));

        assertThat(names).containsExactly("Bienvenidos", "Variables");
    }

    private static List<String> sorted(Node... nodes) {
        return List.of(nodes).stream().sorted(BoundaryNodeOrder.NODES).map(Node::getName).toList();
    }

    private static Node node(NodeType type, String name, int sortOrder) {
        return Node.builder().id(UUID.randomUUID()).type(type).name(name).sortOrder(sortOrder).build();
    }
}
