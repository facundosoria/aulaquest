package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GraphDtos.RulesRequest;
import com.utn.tpi.roadmap.dtos.RuleDto;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Reglas del inicio y el fin de una unidad (HU-64, T-64.1): los crea el
 * sistema, no se mueven y no participan de los prerrequisitos. El profesor
 * edita lo personalizable de P8 (nombre, ícono y descripción) y puede
 * borrarlos; los que borró se restauran con {@code restoreBoundaries}.
 */
@Component
@RequiredArgsConstructor
public class BoundaryNodeGuard {

    // No participan de los prerrequisitos (decisión D2 de T-64.1): el gate da
    // por cumplido un prerrequisito solo con una fila en completed_node, y al
    // inicio y al fin nadie los completa. El inicio se conecta solo con los
    // nodos que no piden nada y el fin con los que nadie pide.

    /** Nodos, para saber el tipo de los prerrequisitos pedidos. */
    private final NodeRepository nodes;

    /**
     * Rechaza el alta a mano de un inicio o un fin.
     *
     * @param type tipo pedido para el nodo nuevo
     * @throws ApiException 400 {@code node.boundary-reserved}
     */
    public void requireCreatable(NodeType type) {
        if (type != null && type.isBoundary()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.boundary-reserved", type);
        }
    }

    /**
     * Rechaza los cambios que un inicio o un fin no admiten.
     *
     * @param node nodo editado
     * @param type tipo pedido; null si no cambia
     * @param mandatory obligatorio pedido; null si no cambia
     * @param sortOrder posición pedida por PATCH; null si no cambia
     */
    public void requireEditable(NodeEntity node, NodeType type, Boolean mandatory, Integer sortOrder) {
        NodeType current = node.getType();
        if (type != null && type != current && (type.isBoundary() || current.isBoundary())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.boundary-reserved", type);
        }
        if (current.isBoundary() && (Boolean.TRUE.equals(mandatory) || sortOrder != null)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.boundary-fixed", node.getId());
        }
    }

    /**
     * Rechaza marcar IA en un inicio o un fin: no son desafíos.
     *
     * @param node nodo editado
     * @throws ApiException 400 {@code node.boundary-fixed}
     */
    public void requireAiFlagEditable(NodeEntity node) {
        if (node.getType().isBoundary()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.boundary-fixed", node.getId());
        }
    }

    /**
     * Posición a la que mueve un PUT: el inicio y el fin se quedan en la suya.
     *
     * @param node nodo editado
     * @param requested posición del PUT, obligatoria en ese contrato
     * @return la pedida, o la actual si el nodo es inicio o fin
     */
    public int positionFor(NodeEntity node, int requested) {
        return node.getType().isBoundary() ? node.getSortOrder() : requested;
    }

    /**
     * Rechaza mover un inicio o un fin a otra unidad: son de la unidad donde
     * nacieron.
     *
     * @param node nodo que se quiere mover
     * @throws ApiException 400 {@code node.boundary-fixed}
     */
    public void requireMovable(NodeEntity node) {
        if (node.getType().isBoundary()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "node.boundary-fixed", node.getId());
        }
    }

    /**
     * Rechaza prerrequisitos que tengan un inicio o un fin en algún extremo.
     *
     * @param nodeId nodo que exige los prerrequisitos
     * @param prerequisiteIds nodos pedidos como prerrequisito
     * @throws ApiException 400 {@code node.boundary-no-prerequisites}
     */
    public void requireNoBoundary(UUID nodeId, Collection<UUID> prerequisiteIds) {
        Set<UUID> involved = new LinkedHashSet<>(prerequisiteIds);
        involved.add(nodeId);
        nodes.findAllById(involved).stream()
                .filter(node -> node.getType().isBoundary())
                .findFirst()
                .ifPresent(node -> {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "node.boundary-no-prerequisites", node.getId());
                });
    }

    /**
     * Nodos que nombra un pedido de reglas, en formato plano o de árbol.
     *
     * @param request reglas pedidas para un nodo
     * @return los prerrequisitos de la lista y las hojas del árbol
     */
    public static Set<UUID> elementsOf(RulesRequest request) {
        Set<UUID> elements = new LinkedHashSet<>();
        if (request.prerequisiteNodeIds() != null) {
            elements.addAll(request.prerequisiteNodeIds());
        }
        collect(request.rule(), elements);
        return elements;
    }

    private static void collect(RuleDto rule, Set<UUID> elements) {
        if (rule == null) {
            return;
        }
        if (rule.elementId() != null) {
            elements.add(rule.elementId());
        }
        if (rule.operands() != null) {
            rule.operands().forEach(operand -> collect(operand, elements));
        }
    }
}
