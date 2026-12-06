package com.utn.tpi.roadmap.graph.view;

import com.utn.tpi.roadmap.dtos.GraphViewDtos.GraphView;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.TypedRelationService;
import com.utn.tpi.roadmap.services.groups.GroupSelectionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
import java.util.function.Predicate;

/**
 * Vista de grafo de un roadmap (HT-18, T-18.5). Lee lo mismo que el editor y
 * /relations: cuando T-18.6 cambie de dónde se lee, esto lo sigue solo.
 */
@Service
@RequiredArgsConstructor
public class GraphViewService {

    /** Unidades y nodos, como los ve el editor. */
    private final GraphService graphService;

    /** Las cinco relaciones y los tipos ocultos (T-65.5). */
    private final TypedRelationService relations;

    /** Comisión con la que el alumno ve el recorrido (HU-44). */
    private final GroupSelectionService groupSelection;

    /** Matrícula activa del alumno, con fallback pull contra Courses. */
    private final EnrollmentResolver enrollmentResolver;

    /**
     * Vista completa del profesor o del staff.
     *
     * @param ref roadmap que resolvió la ruta
     * @return el grafo con todas las piezas y aristas
     */
    @Transactional(readOnly = true)
    public GraphView professorView(RoadmapRef ref) {
        return GraphViewMapper.toProfessorView(sourceOf(ref));
    }

    /**
     * Vista del alumno: unidades visibles de su comisión y aristas visibles.
     *
     * @param ref roadmap que resolvió la ruta
     * @param studentId X-User-Id del alumno
     * @param groupId comisión pedida; null si tiene una sola
     * @return el grafo filtrado
     */
    public GraphView studentView(RoadmapRef ref, UUID studentId, UUID groupId) {
        enrollmentResolver.requireEnrolled(ref.courseCohortId(), studentId);
        Predicate<UUID> inView = groupSelection.selectionFor(ref, studentId, groupId)
                .<Predicate<UUID>>map(selection -> selection.visibleSectionIds()::contains)
                .orElse(sectionId -> true);
        return GraphViewMapper.toStudentView(sourceOf(ref), inView);
    }

    private GraphSource sourceOf(RoadmapRef ref) {
        UUID roadmapId = ref.roadmapId();
        return new GraphSource(graphService.getRoadmap(ref), relations.list(roadmapId),
                relations.hiddenTypes(roadmapId).hiddenTypes());
    }
}
