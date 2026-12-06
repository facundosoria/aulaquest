package com.utn.tpi.roadmap.models;

import java.util.Comparator;

/**
 * Orden de los nodos de una unidad con su inicio y su fin (HU-64, T-64.1):
 * el inicio va primero y el fin último, y en el medio rige la posición.
 */
public final class BoundaryNodeOrder {

    // El inicio y el fin no ocupan posición (las dos tienen sort_order 0), así
    // que el lugar en la lista lo decide el tipo. Entre nodos comunes el orden
    // es el de siempre, por sort_order.

    /** Inicio, nodos de la unidad por posición, fin. */
    public static final Comparator<Node> NODES = Comparator
            .comparingInt(BoundaryNodeOrder::rank)
            .thenComparingInt(Node::getSortOrder);

    private BoundaryNodeOrder() {
    }

    private static int rank(Node node) {
        if (node.getType() == NodeType.START) {
            return 0;
        }
        return node.getType() == NodeType.END ? 2 : 1;
    }
}
