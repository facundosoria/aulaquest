package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.SectionPrerequisiteEntity;
import com.utn.tpi.roadmap.repositories.SectionPrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Lectura de los requisitos vigentes de cada unidad, para que las
 * respuestas del editor muestren las reglas que ya existen.
 * Espejo de {@link PrerequisiteReader} para nodos.
 */
@Service
@RequiredArgsConstructor
public class SectionPrerequisiteReader {

    /** Unidades vigentes. */
    private final SectionRepository sections;

    /** Aristas de prerrequisito entre unidades. */
    private final SectionPrerequisiteRepository prerequisites;

    /**
     * Requisitos vigentes de cada unidad, sin orden garantizado.
     * Deja afuera los que apuntan a una unidad dada de baja: la baja de
     * una unidad da de baja sus reglas como requisito.
     * @param sectionIds unidades que exigen los requisitos
     * @return requisitos por unidad; falta la clave si la unidad no tiene
     */
    @Transactional(readOnly = true)
    public Map<UUID, List<UUID>> prerequisitesOf(Collection<UUID> sectionIds) {
        if (sectionIds.isEmpty()) {
            return Map.of();
        }
        List<SectionPrerequisiteEntity> edges = prerequisites.findBySectionIdIn(sectionIds);
        Set<UUID> alive = sections.findAllById(edges.stream()
                        .map(SectionPrerequisiteEntity::getPrerequisiteSectionId)
                        .collect(Collectors.toSet())).stream()
                .map(SectionEntity::getId)
                .collect(Collectors.toSet());
        return edges.stream()
                .filter(edge -> alive.contains(edge.getPrerequisiteSectionId()))
                .collect(Collectors.groupingBy(SectionPrerequisiteEntity::getSectionId, LinkedHashMap::new,
                        Collectors.mapping(SectionPrerequisiteEntity::getPrerequisiteSectionId,
                                Collectors.toList())));
    }

    /**
     * Requisitos vigentes de una unidad.
     * @param sectionId unidad que los exige
     * @return los requisitos; vacía si no tiene
     */
    @Transactional(readOnly = true)
    public List<UUID> prerequisitesOf(UUID sectionId) {
        return prerequisitesOf(List.of(sectionId)).getOrDefault(sectionId, List.of());
    }
}
