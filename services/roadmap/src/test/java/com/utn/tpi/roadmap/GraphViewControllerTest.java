package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.controllers.GraphViewController;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.RoadmapResponse;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionResponse;
import com.utn.tpi.roadmap.dtos.GraphViewDtos.GraphView;
import com.utn.tpi.roadmap.dtos.RelationDtos.RelationResponse;
import com.utn.tpi.roadmap.graph.model.RelationType;
import com.utn.tpi.roadmap.graph.view.GraphSource;
import com.utn.tpi.roadmap.graph.view.GraphViewMapper;
import com.utn.tpi.roadmap.graph.view.GraphViewService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.UUID;

import static com.utn.tpi.roadmap.graph.testing.GraphViewFixtures.node;
import static com.utn.tpi.roadmap.graph.testing.GraphViewFixtures.nodeEdge;
import static com.utn.tpi.roadmap.graph.testing.GraphViewFixtures.roadmap;
import static com.utn.tpi.roadmap.graph.testing.GraphViewFixtures.section;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HT-18 (T-18.5): contrato web de GET .../graph. Slice MVC con el filtro real
 * del Gateway: el staff recibe la vista completa y el alumno, la filtrada.
 */
@WebMvcTest(GraphViewController.class)
@Import({SecurityConfig.class, LegacyRolePlatformAccess.class})
@EnableWebSecurity
class GraphViewControllerTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** MVC con la cadena de seguridad real. */
    @Autowired
    private MockMvc mvc;

    /** Vista de grafo, simulada. */
    @MockitoBean
    private GraphViewService graphView;

    /** Ruta a roadmap, simulada. */
    @MockitoBean
    private RoadmapResolver roadmaps;

    /** Dueño de la cohorte, simulado. */
    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Profesor dueño de la cohorte del roadmap. */
    private final UUID ownerId = UUID.randomUUID();

    /** Nodo con posición. */
    private final NodeResponse variables = node("Variables", 120, 40);

    /** Nodo sin posición. */
    private final NodeResponse loops = node("Bucles", null, null);

    /** Unidad con los dos nodos. */
    private final SectionResponse basics = section("Fundamentos", 1, variables, loops);

    /** Roadmap dibujado. */
    private final RoadmapResponse roadmap = roadmap(basics);

    /** Ruta resuelta. */
    private final RoadmapRef ref = RoadmapRef.primaryOf(roadmap.courseCohortId(), roadmap.id());

    /** Prerrequisito: Bucles pide Variables. */
    private final RelationResponse requires = nodeEdge(RelationType.REQUIRES, variables, loops, true);

    /** Vista que devuelve el servicio. */
    private final GraphView view = GraphViewMapper.toProfessorView(
            new GraphSource(roadmap, List.of(requires), List.of(RelationType.BELONGS_TO)));

    /**
     * Sólo {@code ownerId} es dueño de la cohorte del roadmap.
     */
    @BeforeEach
    void onlyTheOwnerOwnsTheCourse() {
        when(ownership.isOwner(ownerId, roadmap.courseCohortId())).thenReturn(true);
    }

    @Nested
    class Authorization {

        @Test
        void aProfessorWhoDoesNotOwnTheCourseIs403() throws Exception {
            when(roadmaps.ofRoadmap(roadmap.id())).thenReturn(ref);

            mvc.perform(get(API + "/roadmaps/" + roadmap.id() + "/graph").with(as(Roles.COURSE_PROFESSOR)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("ROADMAP_COURSE_NOT_OWNER"));

            verifyNoInteractions(graphView);
        }

        @Test
        void aProfessorWhoDoesNotOwnTheCourseIs403ByCourseToo() throws Exception {
            when(roadmaps.ofCourse(roadmap.courseCohortId())).thenReturn(ref);

            mvc.perform(get(API + "/courses/" + roadmap.courseCohortId() + "/graph")
                            .with(as(Roles.COURSE_PROFESSOR)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("ROADMAP_COURSE_NOT_OWNER"));

            verifyNoInteractions(graphView);
        }

        @Test
        void theOwnerGetsTheFullView() throws Exception {
            when(roadmaps.ofRoadmap(roadmap.id())).thenReturn(ref);
            when(graphView.professorView(ref)).thenReturn(view);

            mvc.perform(get(API + "/roadmaps/" + roadmap.id() + "/graph").with(owner()))
                    .andExpect(status().isOk());

            verify(ownership).isOwner(ownerId, roadmap.courseCohortId());
            verify(graphView).professorView(ref);
        }

        @Test
        void anAdminGetsTheFullViewWithoutOwningTheCourse() throws Exception {
            when(roadmaps.ofRoadmap(roadmap.id())).thenReturn(ref);
            when(graphView.professorView(ref)).thenReturn(view);

            mvc.perform(get(API + "/roadmaps/" + roadmap.id() + "/graph").with(as(Roles.ADMIN)))
                    .andExpect(status().isOk());

            verify(ownership, never()).isOwner(any(), any());
        }

        @Test
        void aGestorGetsTheFullViewWithoutOwningTheCourse() throws Exception {
            when(roadmaps.ofRoadmap(roadmap.id())).thenReturn(ref);
            when(graphView.professorView(ref)).thenReturn(view);

            mvc.perform(get(API + "/roadmaps/" + roadmap.id() + "/graph").with(as(Roles.GESTOR)))
                    .andExpect(status().isOk());

            verify(ownership, never()).isOwner(any(), any());
        }

        @Test
        void aStudentIsNeverAskedToOwnTheCourse() throws Exception {
            UUID studentId = UUID.randomUUID();
            when(roadmaps.ofRoadmap(roadmap.id())).thenReturn(ref);
            when(graphView.studentView(ref, studentId, null)).thenReturn(view);

            mvc.perform(get(API + "/roadmaps/" + roadmap.id() + "/graph").with(as(Roles.STUDENT, studentId)))
                    .andExpect(status().isOk());

            verify(ownership, never()).isOwner(any(), any());
        }

        @Test
        void aRoleOutsideTheCourseIs403() throws Exception {
            mvc.perform(get(API + "/roadmaps/" + roadmap.id() + "/graph").with(as("AUDITOR")))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));

            verifyNoInteractions(graphView, roadmaps);
        }

        @Test
        void anUnknownRoadmapIs404BeforeCheckingTheOwner() throws Exception {
            UUID missing = UUID.randomUUID();
            when(roadmaps.ofRoadmap(missing))
                    .thenThrow(new ApiException(HttpStatus.NOT_FOUND, "roadmap.not-found-by-id", missing));

            mvc.perform(get(API + "/roadmaps/" + missing + "/graph").with(as(Roles.COURSE_PROFESSOR)))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("ROADMAP_NOT_FOUND_BY_ID"));

            verify(ownership, never()).isOwner(any(), any());
        }
    }

    @Nested
    class ByRoadmap {

        @Test
        void returnsNodesInSnakeCase() throws Exception {
            when(roadmaps.ofRoadmap(roadmap.id())).thenReturn(ref);
            when(graphView.professorView(ref)).thenReturn(view);

            mvc.perform(get(API + "/roadmaps/" + roadmap.id() + "/graph").with(owner()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.roadmap_id").value(roadmap.id().toString()))
                    .andExpect(jsonPath("$.data.course_id").value(roadmap.courseCohortId().toString()))
                    .andExpect(jsonPath("$.data.nodes[0].id").value(variables.id().toString()))
                    .andExpect(jsonPath("$.data.nodes[0].section_id").value(basics.id().toString()))
                    .andExpect(jsonPath("$.data.nodes[0].type").value("CONTENT"))
                    .andExpect(jsonPath("$.data.nodes[0].sort_order").value(1))
                    .andExpect(jsonPath("$.data.nodes[0].lives_policy").value("STANDARD"))
                    .andExpect(jsonPath("$.data.nodes[0].x").value(120))
                    .andExpect(jsonPath("$.data.nodes[0].y").value(40));
        }

        @Test
        void sendsTheNeverMovedNodeWithNullPosition() throws Exception {
            when(roadmaps.ofRoadmap(roadmap.id())).thenReturn(ref);
            when(graphView.professorView(ref)).thenReturn(view);

            mvc.perform(get(API + "/roadmaps/" + roadmap.id() + "/graph").with(owner()))
                    .andExpect(jsonPath("$.data.nodes[1].x").value(nullValue()))
                    .andExpect(jsonPath("$.data.nodes[1].y").value(nullValue()));
        }

        @Test
        void returnsEdgesWithTheRelationsContract() throws Exception {
            when(roadmaps.ofRoadmap(roadmap.id())).thenReturn(ref);
            when(graphView.professorView(ref)).thenReturn(view);

            mvc.perform(get(API + "/roadmaps/" + roadmap.id() + "/graph").with(owner()))
                    .andExpect(jsonPath("$.data.edges[0].id").value(requires.id().toString()))
                    .andExpect(jsonPath("$.data.edges[0].element").value("node"))
                    .andExpect(jsonPath("$.data.edges[0].source_id").value(variables.id().toString()))
                    .andExpect(jsonPath("$.data.edges[0].target_id").value(loops.id().toString()))
                    .andExpect(jsonPath("$.data.edges[0].relation_type").value("requires"))
                    .andExpect(jsonPath("$.data.edges[0].visible").value(true))
                    .andExpect(jsonPath("$.data.edges[0].affects_unlock").value(true));
        }

        @Test
        void returnsTheLayout() throws Exception {
            when(roadmaps.ofRoadmap(roadmap.id())).thenReturn(ref);
            when(graphView.professorView(ref)).thenReturn(view);

            mvc.perform(get(API + "/roadmaps/" + roadmap.id() + "/graph").with(owner()))
                    .andExpect(jsonPath("$.data.layout.sections[0].id").value(basics.id().toString()))
                    .andExpect(jsonPath("$.data.layout.sections[0].name").value("Fundamentos"))
                    .andExpect(jsonPath("$.data.layout.sections[0].sort_order").value(1))
                    .andExpect(jsonPath("$.data.layout.sections[0].visible").value(true))
                    .andExpect(jsonPath("$.data.layout.sections[0].biome").value("MEADOW"))
                    .andExpect(jsonPath("$.data.layout.hidden_types[0]").value("belongs_to"));
        }

        @Test
        void aStudentGetsTheFilteredViewWithItsGroup() throws Exception {
            UUID studentId = UUID.randomUUID();
            UUID groupId = UUID.randomUUID();
            when(roadmaps.ofRoadmap(roadmap.id())).thenReturn(ref);
            when(graphView.studentView(ref, studentId, groupId)).thenReturn(view);

            mvc.perform(get(API + "/roadmaps/" + roadmap.id() + "/graph").param("group_id", groupId.toString())
                            .with(as(Roles.STUDENT, studentId)))
                    .andExpect(status().isOk());

            verify(graphView).studentView(ref, studentId, groupId);
            verify(graphView, never()).professorView(any());
        }

        @Test
        void aStudentWithoutGroupAsksWithNull() throws Exception {
            UUID studentId = UUID.randomUUID();
            when(roadmaps.ofRoadmap(roadmap.id())).thenReturn(ref);
            when(graphView.studentView(ref, studentId, null)).thenReturn(view);

            mvc.perform(get(API + "/roadmaps/" + roadmap.id() + "/graph").with(as(Roles.STUDENT, studentId)))
                    .andExpect(status().isOk());

            verify(graphView).studentView(ref, studentId, null);
        }

        @Test
        void anUnknownRoadmapIs404() throws Exception {
            UUID missing = UUID.randomUUID();
            when(roadmaps.ofRoadmap(missing))
                    .thenThrow(new ApiException(HttpStatus.NOT_FOUND, "roadmap.not-found-by-id", missing));

            mvc.perform(get(API + "/roadmaps/" + missing + "/graph").with(owner()))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("ROADMAP_NOT_FOUND_BY_ID"));

            verifyNoInteractions(graphView);
        }

        @Test
        void withoutGatewayIdentityIsRejected() throws Exception {
            mvc.perform(get(API + "/roadmaps/" + roadmap.id() + "/graph"))
                    .andExpect(status().isUnauthorized());

            verifyNoInteractions(graphView);
        }
    }

    @Nested
    class ByCourse {

        @Test
        void drawsThePrimaryRoadmap() throws Exception {
            when(roadmaps.ofCourse(roadmap.courseCohortId())).thenReturn(ref);
            when(graphView.professorView(ref)).thenReturn(view);

            mvc.perform(get(API + "/courses/" + roadmap.courseCohortId() + "/graph").with(as(Roles.ADMIN)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.roadmap_id").value(roadmap.id().toString()));
        }

        @Test
        void aCourseWithoutRoadmapIs404() throws Exception {
            UUID courseId = UUID.randomUUID();
            when(roadmaps.ofCourse(courseId))
                    .thenThrow(new ApiException(HttpStatus.NOT_FOUND, "roadmap.not-found", courseId));

            mvc.perform(get(API + "/courses/" + courseId + "/graph").with(as(Roles.ADMIN)))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("ROADMAP_NOT_FOUND"));

            verifyNoInteractions(graphView);
        }
    }

    private RequestPostProcessor owner() {
        return as(Roles.COURSE_PROFESSOR, ownerId);
    }

    private static RequestPostProcessor as(String role) {
        return as(role, UUID.randomUUID());
    }

    private static RequestPostProcessor as(String role, UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }
}
