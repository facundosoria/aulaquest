package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.BoundaryNodeDtos.BackfillReport;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Agrega el inicio y el fin a las unidades que existían antes de T-64.1
 * (HU-64, T-64.3): después, todos los roadmaps pasan la validación de T-64.2.
 */
@Service
@RequiredArgsConstructor
public class BoundaryNodeBackfill {

    // No es una migración de Flyway a propósito: es una operación de datos
    // que se corre una vez por entorno. Tampoco crea aristas: el inicio y el
    // fin se conectan solos (decisión D2 de T-64.1).

    // Desde que el profesor puede borrar el inicio y el fin, repetirlo no es
    // inocuo: no distingue una unidad que nunca los tuvo de una a la que se los
    // borraron, y vuelve a crearlos en las dos. No hay que correrlo después de
    // que los docentes empiecen a editar sus roadmaps.

    // Se recorre por roadmap y no por unidad: una unidad vigente de un roadmap
    // dado de baja no se completa (y no se puede cargar su roadmap).

    /** Roadmaps vigentes, con sus unidades vigentes. */
    private final RoadmapRepository roadmaps;

    /** Crea el inicio y el fin que le falten a una unidad. */
    private final BoundaryNodeService boundaryNodes;

    /**
     * Completa el inicio y el fin de cada unidad vigente de un roadmap
     * vigente que no los tenga.
     *
     * @return unidades revisadas, las completadas y los nodos creados
     */
    @Transactional
    public BackfillReport backfill() {
        List<SectionEntity> units = roadmaps.findAll().stream()
                .flatMap(roadmap -> roadmap.getSections().stream())
                .toList();
        Map<UUID, List<NodeEntity>> created = units.stream()
                .collect(Collectors.toMap(SectionEntity::getId, boundaryNodes::addTo));
        List<UUID> completed = units.stream()
                .map(SectionEntity::getId)
                .filter(id -> !created.get(id).isEmpty())
                .toList();
        int nodes = created.values().stream().mapToInt(List::size).sum();
        return new BackfillReport(units.size(), completed, nodes);
    }
}
