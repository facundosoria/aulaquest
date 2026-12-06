package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CourseMaterial;
import com.utn.tpi.roadmap.clients.courses.CoursesMaterialClient;
import com.utn.tpi.roadmap.clients.courses.MaterialPublicationStatus;
import com.utn.tpi.roadmap.clients.courses.MaterialUnavailableException;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.UnitMaterialDtos.CourseMaterials;
import com.utn.tpi.roadmap.dtos.UnitMaterialDtos.UnitMaterial;
import com.utn.tpi.roadmap.dtos.UnitMaterialDtos.UnitMaterials;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.models.AvailabilityWindow;
import com.utn.tpi.roadmap.models.SectionSource;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Material teórico por unidad para el alumno (HU-46, T-46.1).
 * Una sola llamada a Courses por pedido, solo con las unidades que el
 * alumno tiene desbloqueadas. Solo lectura; el alumno sale del principal.
 * Si Courses no responde, el material sale NOT_AVAILABLE, como en el detalle.
 * La jerarquía se lee en una transacción corta; el material se pide después.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UnitMaterialService {

    /** Nodos vigentes. */
    private final NodeRepository nodes;

    /** Matrícula activa con fallback pull contra Courses (HU-48, T9). */
    private final EnrollmentResolver enrollmentResolver;

    /** Reglas de desbloqueo del nodo: las mismas que decide el gate. */
    private final GateEvaluator gateEvaluator;

    /** Material de Courses por lote (HU-42). */
    private final CoursesMaterialClient materials;

    /** Permite evaluar ancestros lazy sin retener la transacción durante HTTP. */
    private final TransactionTemplate transactions;

    /**
     * Material de todas las unidades del roadmap, con el bloqueado oculto.
     * Los nodos sin material vinculado (content_id) no se listan. Un curso
     * sin roadmap todavía responde sin unidades.
     * @param ref roadmap que resolvió la ruta (T-17.2)
     * @param studentId alumno autenticado por el Gateway
     * @return las unidades con su material
     */
    public CourseMaterials materialsOf(RoadmapRef ref, UUID studentId) {
        UUID courseCohortId = ref.courseCohortId();
        enrollmentResolver.requireEnrolled(courseCohortId, studentId);
        List<NodeEntity> linked = transactions.execute(status -> ref.roadmapId() == null
                ? List.of() : nodes.findLinkedContentByRoadmap(ref.roadmapId()).stream()
                        .filter(node -> node.getSection().isVisibleToStudent())
                        .toList());
        Instant now = Instant.now();
        Map<UUID, Boolean> unlocked = new HashMap<>();
        linked.forEach(node -> unlocked.put(node.getId(), isUnlocked(node, studentId, now)));
        Map<UUID, CourseMaterial> fetched = fetchOnce(courseCohortId, linked, unlocked);
        Map<SectionEntity, List<UnitMaterial>> bySection = linked.stream()
                .collect(Collectors.groupingBy(NodeEntity::getSection, LinkedHashMap::new,
                        Collectors.mapping(node -> unlocked.get(node.getId())
                                ? view(node, fetched) : UnitMaterial.locked(node.getId(), node.getContentId()),
                                Collectors.toList())));
        List<UnitMaterials> units = bySection.entrySet().stream()
                .map(e -> new UnitMaterials(e.getKey().getId(), e.getKey().getName(), e.getValue()))
                .toList();
        return new CourseMaterials(courseCohortId, units);
    }

    /**
     * Aplica HU-05: nodo disponible, prerrequisitos cumplidos,
     * ventana abierta y unidad requisito completa.
     * @param node nodo de contenido que vincula el material
     * @param studentId alumno
     * @param now instante común a todos los nodos del pedido
     * @return true si el alumno puede ver el material
     */
    private boolean isUnlocked(NodeEntity node, UUID studentId, Instant now) {
        AvailabilityWindow window = AvailabilityWindow.of(node.getSection().getAvailableFrom(),
                node.getSection().getAvailableUntil(), node.getAvailableFrom(), node.getAvailableUntil());
        return node.isAvailable() && window.isOpenAt(now)
                && gateEvaluator.unlockBlock(node, studentId).isEmpty();
    }

    /**
     * Pide a Courses el material de las unidades desbloqueadas, en una sola
     * llamada; sin unidades que pedir no llama. Un 404 o una caída = "nada".
     * @param courseCohortId cohorte
     * @param linked nodos con material vinculado
     * @param unlocked desbloqueo por nodo
     * @return material por contentId
     */
    private Map<UUID, CourseMaterial> fetchOnce(UUID courseCohortId, List<NodeEntity> linked,
                                                Map<UUID, Boolean> unlocked) {
        Set<UUID> sectionIds = new LinkedHashSet<>();
        boolean hasCohortContent = linked.stream()
                .filter(node -> unlocked.get(node.getId()))
                .anyMatch(node -> node.getSection().getCourseSectionId() == null
                        && node.getSection().getRoadmap().getSectionSource() == SectionSource.OWN);
        linked.stream()
                .filter(node -> unlocked.get(node.getId()))
                .map(node -> node.getSection().getCourseSectionId())
                .filter(Objects::nonNull)
                .forEach(sectionIds::add);
        Map<UUID, CourseMaterial> byContent = new HashMap<>();
        if (sectionIds.isEmpty() && !hasCohortContent) {
            return byContent;
        }
        try {
            if (!sectionIds.isEmpty()) {
                materials.materialOf(courseCohortId, sectionIds)
                        .forEach(material -> byContent.putIfAbsent(material.contentId(), material));
            }
            if (hasCohortContent) {
                materials.cohortMaterialOf(courseCohortId)
                        .forEach(material -> byContent.putIfAbsent(material.contentId(), material));
            }
        } catch (MaterialUnavailableException e) {
            log.warn("Courses no respondió el material de {} unidades: queda no disponible. {}",
                    sectionIds.size(), e.getMessage());
        } catch (ApiException e) {
            if (!HttpStatus.NOT_FOUND.equals(e.getStatusCode())) {
                throw e;
            }
        }
        return byContent;
    }

    /**
     * Material de un nodo desbloqueado; ausente en Courses es no disponible.
     * @param node nodo desbloqueado
     * @param fetched material devuelto por Courses
     * @return el material para el alumno
     */
    private static UnitMaterial view(NodeEntity node, Map<UUID, CourseMaterial> fetched) {
        CourseMaterial material = fetched.get(node.getContentId());
        if (material == null) {
            return new UnitMaterial(node.getId(), node.getContentId(), null, null,
                    MaterialPublicationStatus.NOT_AVAILABLE.name(), null, null);
        }
        boolean openable = material.isOpenable();
        return new UnitMaterial(node.getId(), material.contentId(), material.title(), material.type(),
                material.status().name(), openable ? material.accessUrl() : null,
                openable ? material.accessUrlExpiresAt() : null);
    }
}
