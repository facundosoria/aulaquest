package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.SectionPrerequisiteEntity;
import com.utn.tpi.roadmap.repositories.SectionPrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Escritura de requisitos de unidad. Espejo de {@link PrerequisiteEditor}
 * para nodos: el ciclo lo decide {@link DependencyGraphService}; acá solo se
 * valida y se persiste, siempre sin efectos parciales.
 */
@Service
@RequiredArgsConstructor
public class SectionPrerequisiteEditor {

    /** Unidades vigentes. */
    private final SectionRepository sections;

    /** Aristas de prerrequisito entre unidades. */
    private final SectionPrerequisiteRepository prerequisites;

    /**
     * Deja vigentes solo los requisitos pedidos: conserva, da de baja o agrega.
     * Restaura los dados de baja antes: la restricción única los incluye.
     * @param sectionId unidad que exige los requisitos
     * @param wanted requisitos que tienen que quedar vigentes
     */
    @Transactional
    public void replacePrerequisites(UUID sectionId, Set<UUID> wanted) {
        Map<UUID, SectionPrerequisiteEntity> stored = storedEdges(sectionId);
        stored.forEach((prerequisiteId, edge) -> {
            boolean active = edge.getDeletedAt() == null;
            if (!wanted.contains(prerequisiteId)) {
                edge.setDeletedWithSectionId(null);
            }
            if (wanted.contains(prerequisiteId) && !active) {
                edge.softRestore();
            } else if (!wanted.contains(prerequisiteId) && active) {
                edge.softDelete();
            }
        });
        wanted.stream()
                .filter(prerequisiteId -> !stored.containsKey(prerequisiteId))
                .forEach(prerequisiteId -> prerequisites.save(newEdge(sectionId, prerequisiteId)));
    }

    /**
     * Exige que el requisito sea otra unidad del mismo roadmap.
     * La unidad no puede exigirse a sí misma.
     * @param sectionId unidad que exige
     * @param prerequisiteId requisito propuesto
     * @param roadmapId identificador del roadmap
     */
    public void requireInRoadmap(UUID sectionId, UUID prerequisiteId, UUID roadmapId) {
        boolean inRoadmap = !sectionId.equals(prerequisiteId) && sections.findById(prerequisiteId)
                .map(prerequisite -> roadmapId.equals(prerequisite.getRoadmap().getId()))
                .orElse(false);
        if (!inRoadmap) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "section.prerequisite-invalid",
                    sectionId, prerequisiteId);
        }
    }

    /**
     * Da de baja lógica las aristas que tocan alguna de las unidades dadas
     * (baja o sync): la regla de una unidad dada de baja viaja con ella, y
     * exigir una unidad dada de baja deja de regir.
     * @param sectionIds unidades que se van
     */
    @Transactional
    public void giveUpTouching(java.util.Collection<UUID> sectionIds) {
        giveUpTouching(sectionIds, null, Instant.now());
    }

    /**
     * Baja coordinada con la sección para preservar bajas históricas al restaurar.
     * @param sectionIds unidades que se van
     * @param originSectionId sección de origen; null indica baja manual
     * @param deletedAt instante compartido de la operación
     */
    @Transactional
    public void giveUpTouching(java.util.Collection<UUID> sectionIds, UUID originSectionId, Instant deletedAt) {
        if (sectionIds == null || sectionIds.isEmpty()) {
            return;
        }
        prerequisites.findActiveTouching(sectionIds).forEach(edge -> {
            if (originSectionId == null) {
                edge.softDelete(deletedAt);
            } else {
                edge.softDeleteWithSection(originSectionId, deletedAt);
            }
        });
    }

    /**
     * Restaura solo bajas coordinadas pendientes cuyos dos extremos estén activos.
     * Las bajas manuales y las relaciones con un extremo aún eliminado no se activan.
     * @param sectionIds unidades que vuelven
     */
    @Transactional
    public void restoreTouching(java.util.Collection<UUID> sectionIds) {
        if (sectionIds == null || sectionIds.isEmpty()) {
            return;
        }
        prerequisites.flush();
        prerequisites.findRestorableTouching(sectionIds).forEach(SectionPrerequisiteEntity::softRestore);
    }

    /**
     * Aristas de la unidad, también las dadas de baja (para restaurar).
     * @param sectionId unidad
     * @return aristas por requisito
     */
    private Map<UUID, SectionPrerequisiteEntity> storedEdges(UUID sectionId) {
        return prerequisites.findAllIncludingDeletedBySectionId(sectionId).stream()
                .collect(Collectors.toMap(SectionPrerequisiteEntity::getPrerequisiteSectionId,
                        Function.identity()));
    }

    /**
     * Arma una arista nueva.
     * @param sectionId unidad que exige
     * @param prerequisiteId requisito
     * @return la arista sin guardar
     */
    private static SectionPrerequisiteEntity newEdge(UUID sectionId, UUID prerequisiteId) {
        SectionPrerequisiteEntity edge = new SectionPrerequisiteEntity();
        edge.setSectionId(sectionId);
        edge.setPrerequisiteSectionId(prerequisiteId);
        return edge;
    }
}
