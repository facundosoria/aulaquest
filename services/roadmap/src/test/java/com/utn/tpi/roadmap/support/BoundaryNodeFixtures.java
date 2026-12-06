package com.utn.tpi.roadmap.support;

import com.utn.tpi.roadmap.dtos.RuleDto;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;

import java.util.List;
import java.util.UUID;

/**
 * Datos de prueba del inicio y el fin de una unidad (HU-64, T-64.1): nodos
 * sueltos sin base y árboles de reglas para los tests del guardia.
 */
public final class BoundaryNodeFixtures {

    private BoundaryNodeFixtures() {
    }

    /**
     * Nodo sin guardar del tipo y la posición pedidos.
     *
     * @param type tipo del nodo
     * @param sortOrder posición
     * @return el nodo
     */
    public static NodeEntity node(NodeType type, int sortOrder) {
        NodeEntity node = new NodeEntity();
        node.setSection(new SectionEntity());
        node.setType(type);
        node.setName(type.name());
        node.setSortOrder(sortOrder);
        return node;
    }

    /**
     * Hoja de un árbol de reglas que apunta a un nodo.
     *
     * @param elementId nodo de la hoja
     * @return la hoja
     */
    public static RuleDto leaf(UUID elementId) {
        return new RuleDto(null, null, null, elementId);
    }

    /**
     * Grupo de un árbol de reglas.
     *
     * @param op AND u OR
     * @param operands hojas o subgrupos
     * @return el grupo
     */
    public static RuleDto group(PrerequisiteMode op, RuleDto... operands) {
        return new RuleDto(op, null, List.of(operands), null);
    }
}
