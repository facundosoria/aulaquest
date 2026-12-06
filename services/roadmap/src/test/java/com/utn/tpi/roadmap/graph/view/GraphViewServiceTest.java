package com.utn.tpi.roadmap.graph.view;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.RoadmapResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.dtos.GraphViewDtos.GraphView;
import com.utn.tpi.roadmap.dtos.GraphViewDtos.GraphViewSection;
import com.utn.tpi.roadmap.dtos.RelationDtos.HiddenTypesResponse;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationResponse;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.TypedRelationService;
import com.utn.tpi.roadmap.services.groups.GroupSelection;
import com.utn.tpi.roadmap.services.groups.GroupSelectionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.utn.tpi.roadmap.graph.testing.GraphViewFixtures.node;
import static com.utn.tpi.roadmap.graph.testing.GraphViewFixtures.nodeEdge;
import static com.utn.tpi.roadmap.graph.testing.GraphViewFixtures.roadmap;
import static com.utn.tpi.roadmap.graph.testing.GraphViewFixtures.section;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Vista de grafo (HT-18, T-18.5): junta el editor, las relaciones y los tipos
 * ocultos del mismo roadmap, y filtra para el alumno.
 */
@ExtendWith(MockitoExtension.class)
class GraphViewServiceTest {

    /** Unidades y nodos. */
    @Mock
    private GraphService graphService;

    /** Relaciones y tipos ocultos. */
    @Mock
    private TypedRelationService relations;

    /** Comisión del alumno. */
    @Mock
    private GroupSelectionService groupSelection;

    /** Matrícula activa del alumno. */
    @Mock
    private EnrollmentResolver enrollmentResolver;

    /** Servicio probado. */
    @InjectMocks
    private GraphViewService service;

    /** Nodo de la unidad 1. */
    private final NodeResponse variables = node("Variables", 1, 1);

    /** Nodo de la unidad 2. */
    private final NodeResponse arrays = node("Arreglos", 2, 2);

    /** Unidad 1. */
    private final SectionResponse basics = section("Fundamentos", 1, variables);

    /** Unidad 2. */
    private final SectionResponse data = section("Datos", 2, arrays);

    /** Roadmap leído por el editor. */
    private final RoadmapResponse roadmap = roadmap(basics, data);

    /** Ruta resuelta. */
    private final RoadmapRef ref = RoadmapRef.primaryOf(roadmap.courseCohortId(), roadmap.id());

    /** Relación de un tipo que el profesor ocultó. */
    private final RelationResponse related = nodeEdge(RelationType.RELATED_TO, variables, arrays, true);

    /** Alumno que consulta. */
    private final UUID studentId = UUID.randomUUID();

    @BeforeEach
    void readings() {
        lenient().when(graphService.getRoadmap(ref)).thenReturn(roadmap);
        lenient().when(relations.list(roadmap.id())).thenReturn(List.of(related));
        lenient().when(relations.hiddenTypes(roadmap.id()))
                .thenReturn(new HiddenTypesResponse(roadmap.id(), List.of(RelationType.RELATED_TO)));
    }

    @Nested
    class Professor {

        @Test
        void readsTheRoadmapTheRouteResolved() {
            GraphView view = service.professorView(ref);

            assertThat(view.roadmapId()).isEqualTo(roadmap.id());
            assertThat(view.nodes()).hasSize(2);
        }

        @Test
        void seesTheHiddenTypeEdgesToEditThem() {
            GraphView view = service.professorView(ref);

            assertThat(view.edges()).containsExactly(related);
            assertThat(view.layout().hiddenTypes()).containsExactly(RelationType.RELATED_TO);
        }

        @Test
        void neverAsksForAGroup() {
            service.professorView(ref);

            verifyNoInteractions(groupSelection);
        }
    }

    @Nested
    class Student {

        @Test
        void withoutTheGroupFlagSeesEveryVisibleUnit() {
            when(groupSelection.selectionFor(ref, studentId, null)).thenReturn(Optional.empty());

            GraphView view = service.studentView(ref, studentId, null);

            assertThat(view.layout().sections()).hasSize(2);
        }

        @Test
        void doesNotSeeTheEdgesOfAHiddenType() {
            when(groupSelection.selectionFor(ref, studentId, null)).thenReturn(Optional.empty());

            assertThat(service.studentView(ref, studentId, null).edges()).isEmpty();
        }

        @Test
        void requiresAnActiveEnrollmentEvenWithoutTheGroupFlag() {
            when(groupSelection.selectionFor(ref, studentId, null)).thenReturn(Optional.empty());

            service.studentView(ref, studentId, null);

            verify(enrollmentResolver).requireEnrolled(ref.courseCohortId(), studentId);
        }

        @Test
        void rejectsAStudentWhoIsNotEnrolled() {
            when(enrollmentResolver.requireEnrolled(ref.courseCohortId(), studentId))
                    .thenThrow(new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled",
                            ref.courseCohortId()));

            assertThatThrownBy(() -> service.studentView(ref, studentId, null))
                    .isInstanceOf(ApiException.class);
            verifyNoInteractions(groupSelection);
        }

        @Test
        void withAGroupSeesOnlyItsUnits() {
            UUID groupId = UUID.randomUUID();
            when(groupSelection.selectionFor(ref, studentId, groupId))
                    .thenReturn(Optional.of(new GroupSelection(List.of(), groupId, Set.of(basics.id()))));

            GraphView view = service.studentView(ref, studentId, groupId);

            assertThat(view.layout().sections()).extracting(GraphViewSection::id).containsExactly(basics.id());
            assertThat(view.nodes()).hasSize(1);
        }
    }
}
