package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.services.groups.GroupAccessService;
import com.utn.tpi.roadmap.services.groups.UnitAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** Restricciones remotas del avance, resueltas fuera de la lectura local. */
@Component
@RequiredArgsConstructor
public class ProgressAccessReader {

    /** Roadmap del ámbito solicitado. */
    private final RoadmapRepository roadmaps;

    /** Evaluación compartida con el gate. */
    private final GroupAccessService groupAccess;

    /** Lectura corta de los identificadores locales. */
    private final TransactionTemplate transactions;

    /**
     * Prepara una decisión sin HTTP para cada nodo del progreso.
     * @param ref ámbito ya autorizado
     * @param studentId alumno consultado
     * @param counts secciones incluidas en la respuesta
     * @return lector por nodo; no concede acceso a una sección no resuelta
     */
    public Function<NodeEntity, UnitAccess> resolve(RoadmapRef ref, UUID studentId,
                                                    Predicate<SectionEntity> counts) {
        AccessScope scope = transactions.execute(status -> scopeOf(ref, counts));
        Map<UUID, UnitAccess> access = scope.archived() ? Map.of()
                : groupAccess.accessBySectionIncludingDates(ref.courseCohortId(), studentId, scope.sectionIds());
        return node -> {
            UUID courseSectionId = node.getSection().getCourseSectionId();
            UnitAccess decision = scope.archived() || courseSectionId == null ? UnitAccess.ALLOWED
                    : access.getOrDefault(courseSectionId, UnitAccess.UNRESOLVED);
            groupAccess.requireResolved(decision, node.getId());
            return decision;
        };
    }

    private AccessScope scopeOf(RoadmapRef ref, Predicate<SectionEntity> counts) {
        RoadmapEntity roadmap = roadmaps.findById(ref.requireRoadmapId()).orElseThrow(ref::notFound);
        Set<UUID> ids = roadmap.getSections().stream().filter(counts)
                .map(SectionEntity::getCourseSectionId).filter(Objects::nonNull).collect(Collectors.toSet());
        return new AccessScope(roadmap.isArchived(), Set.copyOf(ids));
    }

    /**
     * Copia local sin entidades lazy fuera de la transacción.
     * @param archived si el roadmap está archivado
     * @param sectionIds secciones incluidas de Courses
     */
    private record AccessScope(boolean archived, Set<UUID> sectionIds) {
    }
}
