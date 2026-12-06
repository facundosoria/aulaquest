package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsProperties;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.RoadmapResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.models.AvailabilityWindow;
import com.utn.tpi.roadmap.entities.StudentNodeExceptionEntity;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.services.groups.GroupSelection;
import com.utn.tpi.roadmap.services.groups.GroupSelectionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Desafíos del roadmap que ve el alumno con su ventana efectiva ya resuelta,
 * con la misma regla que el gate: la de su unidad intersecada con la del nodo
 * y con las condiciones DATE de Courses de la unidad para su comisión. La
 * comparten los próximos desafíos del Home y el calendario del alumno, para
 * que las dos vistas den las mismas fechas.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class StudentChallengeWindows {

    /** Roadmap armado igual que la vista del mapa. */
    private final GraphService graph;

    /** Comisión con la que el alumno ve la cohorte. */
    private final GroupSelectionService groupSelection;

    /** Nodos que el alumno ya superó. */
    private final CompletedNodeRepository completedNodes;

    /** Condiciones de las secciones de Courses. */
    private final CourseRestrictionsClient restrictions;

    /** Zona horaria de las condiciones DATE. */
    private final CourseRestrictionsProperties restrictionProperties;

    /** Excepciones vivas del alumno, por lote. */
    private final StudentExceptionReader exceptions;

    /**
     * Desafíos visibles para el alumno con su ventana efectiva. Excluye
     * contenidos, nodos no disponibles, desafíos dados de baja y unidades que
     * Courses no reconoce. Un roadmap archivado o inexistente no tiene desafíos.
     * @param ref roadmap que resolvió la ruta para el alumno
     * @param studentId alumno autenticado
     * @param groupId comisión elegida; opcional si tiene una sola
     * @return los desafíos con su ventana, en el orden del roadmap
     * @throws com.utn.tpi.roadmap.common.web.ApiException 503 si Courses no responde
     */
    public List<ResolvedChallenge> resolve(RoadmapRef ref, UUID studentId, UUID groupId) {
        if (ref.roadmapId() == null) {
            return List.of();
        }
        RoadmapResponse full = graph.getRoadmap(ref);
        if (full.archived()) {
            return List.of();
        }
        Optional<GroupSelection> selection = groupSelection.selectionFor(ref, studentId, groupId);
        RoadmapResponse roadmap = selection.map(full::forGroup).orElseGet(full::visibleOnly);
        List<SectionResponse> sections = new ArrayList<>();
        roadmap.sections().forEach(section -> flatten(section, sections));
        Map<UUID, StudentNodeExceptionEntity> overrides = exceptions.forNodes(
                ref.courseCohortId(), studentId,
                sections.stream().flatMap(section -> section.nodes().stream()).map(NodeResponse::id).toList());
        Scope scope = new Scope(roadmap.id(), restrictionsOf(sections), groupIdsOf(selection), overrides);
        List<ResolvedChallenge> out = new ArrayList<>();
        sections.forEach(section -> collect(section, scope, out));
        return out;
    }

    /**
     * Nodos que el alumno ya completó entre los dados.
     * @param studentId alumno
     * @param challenges desafíos a revisar
     * @return los ids de nodo completados
     */
    public Set<UUID> completedOf(UUID studentId, Collection<ResolvedChallenge> challenges) {
        if (challenges.isEmpty()) {
            return Set.of();
        }
        List<UUID> nodeIds = challenges.stream().map(challenge -> challenge.node().id()).toList();
        return new HashSet<>(completedNodes.findNodeIdsByStudentIdAndNodeIdIn(studentId, nodeIds));
    }

    private static void flatten(SectionResponse section, List<SectionResponse> out) {
        out.add(section);
        section.subsections().forEach(child -> flatten(child, out));
    }

    private Map<UUID, SectionGroupRestriction> restrictionsOf(List<SectionResponse> sections) {
        Set<UUID> courseSectionIds = sections.stream()
                .map(SectionResponse::courseSectionId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return courseSectionIds.isEmpty() ? Map.of() : restrictions.restrictionsOf(courseSectionIds);
    }

    private static Set<UUID> groupIdsOf(Optional<GroupSelection> selection) {
        return selection.map(chosen -> chosen.availableGroups().stream()
                        .map(CourseGroup::id)
                        .collect(Collectors.toSet()))
                .orElseGet(Set::of);
    }

    private void collect(SectionResponse section, Scope scope, List<ResolvedChallenge> out) {
        UUID courseSectionId = section.courseSectionId();
        if (courseSectionId != null && !scope.restrictions().containsKey(courseSectionId)) {
            // Courses no reconoce la unidad: el gate la rechaza (node.unit-unresolved).
            return;
        }
        AvailabilityWindow courses = courseSectionId == null ? null
                : CourseDateWindows.studentWindow(scope.restrictions().get(courseSectionId),
                        restrictionProperties.zone(), scope.groupIds());
        for (NodeResponse node : section.nodes()) {
            NodeRequest data = node.data();
            if (data.challengeId() == null || !node.available() || !node.challengePublished()
                    || node.challengeUnavailable()) {
                continue;
            }
            out.add(new ResolvedChallenge(scope.roadmapId(), section, node,
                    effectiveWindow(section, data, courses, scope.exceptions().get(node.id()))));
        }
    }

    /**
     * Ventana efectiva: unidad ∩ nodo, y ∩ Courses si la unidad tiene condiciones DATE.
     * @param section unidad del nodo
     * @param node datos del nodo
     * @param courses ventana de Courses para el alumno, o null si no limita
     * @return la ventana efectiva (puede quedar vacía)
     */
    static AvailabilityWindow effectiveWindow(SectionResponse section, NodeRequest node,
                                              AvailabilityWindow courses) {
        return effectiveWindow(section, node, courses, null);
    }

    static AvailabilityWindow effectiveWindow(SectionResponse section, NodeRequest node,
                                              AvailabilityWindow courses, StudentNodeExceptionEntity exception) {
        AvailabilityWindow roadmap = exception != null && exception.getAvailableUntil() != null
                ? new AvailabilityWindow(null, exception.getAvailableUntil())
                : AvailabilityWindow.of(section.availableFrom(), section.availableUntil(),
                        node.availableFrom(), node.availableUntil());
        return courses == null ? roadmap
                : AvailabilityWindow.of(courses.from(), courses.until(), roadmap.from(), roadmap.until());
    }

    /**
     * Desafío del roadmap del alumno con su ventana efectiva.
     * @param roadmapId roadmap del nodo
     * @param section unidad del nodo
     * @param node nodo del desafío
     * @param window ventana efectiva; puede quedar vacía si abre cuando ya cerró
     */
    public record ResolvedChallenge(UUID roadmapId, SectionResponse section, NodeResponse node,
                                    AvailabilityWindow window) {

        /**
         * Si la ventana no puede abrir nunca: abre cuando ya cerró.
         * @return true si {@code from >= until}
         */
        public boolean emptyWindow() {
            return window.from() != null && window.until() != null && !window.from().isBefore(window.until());
        }
    }

    /**
     * Datos compartidos por todas las unidades de una consulta.
     * @param roadmapId roadmap consultado
     * @param restrictions condiciones de Courses por sección de Courses
     * @param groupIds comisiones del alumno
     * @param exceptions excepciones vivas por nodo
     */
    private record Scope(UUID roadmapId, Map<UUID, SectionGroupRestriction> restrictions, Set<UUID> groupIds,
                         Map<UUID, StudentNodeExceptionEntity> exceptions) {
    }
}
