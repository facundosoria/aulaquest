package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Crea el inicio y el fin de cada unidad (HU-64, T-64.1, DEC-018): todas las
 * unidades nuevas traen «Bienvenidos» y «Felicitaciones».
 */
@Service
@RequiredArgsConstructor
public class BoundaryNodeService {

    // El inicio y el fin del roadmap entero son el START de la primera unidad
    // y el END de la última (decisión D1 de T-64.1): node.section_id es
    // obligatorio y no hace falta otro esquema para un nodo sin unidad.

    /** Nombre del inicio con el que nace cada unidad; el profesor lo puede cambiar. */
    public static final String START_NAME = "Bienvenidos";

    /** Nombre del fin con el que nace cada unidad; el profesor lo puede cambiar. */
    public static final String END_NAME = "Felicitaciones";

    // Posición fuera del rango 1..n que renumeran shiftNodes y moveNode: los
    // nodos del profesor nunca empujan al inicio ni al fin. El orden visible
    // lo da BoundaryNodeOrder, no esta posición.
    /** Posición del inicio y del fin. */
    public static final int BOUNDARY_SORT_ORDER = 0;

    /** Nodos de la unidad, para no duplicar el inicio o el fin. */
    private final NodeRepository nodes;

    /**
     * Agrega a la unidad el inicio y el fin que le falten.
     *
     * @param section unidad ya guardada
     * @return los nodos creados; vacía si ya los tenía o es una subsección
     */
    @Transactional
    public List<NodeEntity> addTo(SectionEntity section) {
        // Una subsección es una zona de su unidad: el inicio y el fin son los
        // del padre (S2 de T-58.2), así que no se le agregan propios.
        if (section.isSubsection()) {
            return List.of();
        }
        Set<NodeType> present = nodes.findBySectionOrderBySortOrderAsc(section).stream()
                .map(NodeEntity::getType)
                .filter(NodeType::isBoundary)
                .collect(Collectors.toSet());
        List<NodeEntity> created = new ArrayList<>();
        if (!present.contains(NodeType.START)) {
            created.add(nodes.save(boundary(section, NodeType.START, START_NAME)));
        }
        if (!present.contains(NodeType.END)) {
            created.add(nodes.save(boundary(section, NodeType.END, END_NAME)));
        }
        // La unidad cargada en esta transacción no ve los nodos recién
        // guardados: se suman a su lista para que la respuesta del alta ya
        // los traiga.
        section.getNodes().addAll(created);
        return created;
    }

    // No son obligatorios ni tienen desafío ni material: no cuentan para el
    // avance, para completar la unidad ni para el ranking, y nunca bloquean.
    private static NodeEntity boundary(SectionEntity section, NodeType type, String name) {
        NodeEntity node = new NodeEntity();
        node.setSection(section);
        node.setType(type);
        node.setName(name);
        node.setSortOrder(BOUNDARY_SORT_ORDER);
        node.setMandatory(false);
        node.setLivesPolicy(LivesPolicy.STANDARD);
        return node;
    }
}
