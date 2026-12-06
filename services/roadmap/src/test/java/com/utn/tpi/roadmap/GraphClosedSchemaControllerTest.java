package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.services.StudentNodeExceptionService;
import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.security.SecurityConfig;
import com.utn.tpi.roadmap.controllers.GraphController;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodePatch;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeResponse;
import com.utn.tpi.roadmap.graph.testing.ClosedSchemaFixtures;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.services.EnrollmentResolver;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.NodeCreationIdempotencyService;
import com.utn.tpi.roadmap.services.NodeEditLogService;
import com.utn.tpi.roadmap.services.RoadmapResolver;
import com.utn.tpi.roadmap.services.groups.GroupSelectionService;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import com.utn.tpi.roadmap.security.LegacyRolePlatformAccess;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HT-18 (T-18.7, DEC-018): el editor rechaza con 400 los campos que no son
 * del modelo y los tipos de nodo fuera del catálogo, sin llegar al servicio.
 * Slice MVC con el filtro real del Gateway y el JsonMapper de Spring.
 */
@WebMvcTest(GraphController.class)
@Import({SecurityConfig.class, LegacyRolePlatformAccess.class})
@EnableWebSecurity
class GraphClosedSchemaControllerTest {

    /** Excepciones por alumno, simuladas en el slice del controlador. */
    @MockitoBean
    private StudentNodeExceptionService studentExceptions;

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    /** MVC con la cadena de seguridad real. */
    @Autowired
    private MockMvc mvc;

    /** Lógica del editor, simulada. */
    @MockitoBean
    private GraphService graphService;

    /** Dueño de la cohorte, simulado. */
    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Log de edición, simulado. */
    @MockitoBean
    private NodeEditLogService editLog;

    @MockitoBean
    private NodeCreationIdempotencyService nodeCreationIdempotency;

    /** Comisión del alumno, simulada. */
    @MockitoBean
    private GroupSelectionService groupSelection;

    /** Matrícula activa, simulada. */
    @MockitoBean
    private EnrollmentResolver enrollmentResolver;

    /** Ruta a roadmap, simulada. */
    @MockitoBean
    private RoadmapResolver roadmaps;

    /** Cohorte del profesor. */
    private final UUID courseId = UUID.randomUUID();

    /** Profesor dueño de la cohorte. */
    private final UUID professorId = UUID.randomUUID();

    /** Unidad editada. */
    private final UUID sectionId = UUID.randomUUID();

    /** Nodo editado. */
    private final UUID nodeId = UUID.randomUUID();

    @Nested
    class FreeFieldInANode {

        @Test
        void createIsRejectedNamingTheField() throws Exception {
            String body = ClosedSchemaFixtures.withField(ClosedSchemaFixtures.NODE_REQUEST, "color", "\"rojo\"");

            mvc.perform(json(post(API + "/sections/" + sectionId + "/nodes"), body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ROADMAP_PROPERTY_UNKNOWN"))
                    .andExpect(jsonPath("$.params.property").value("color"))
                    .andExpect(jsonPath("$.errors").isEmpty())
                    .andExpect(jsonPath("$.detail").value(containsString("color")));

            verifyNoInteractions(graphService);
        }

        @Test
        void fullEditIsRejectedWhenTheFieldIsAKeyValueMap() throws Exception {
            String body = ClosedSchemaFixtures.withField(ClosedSchemaFixtures.NODE_REQUEST, "metadata",
                    "{\"nivel\":\"alto\"}");

            mvc.perform(json(put(API + "/nodes/" + nodeId), body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ROADMAP_PROPERTY_UNKNOWN"))
                    .andExpect(jsonPath("$.params.property").value("metadata"));

            verifyNoInteractions(graphService);
        }

        @Test
        void partialEditIsRejected() throws Exception {
            String body = ClosedSchemaFixtures.withField(ClosedSchemaFixtures.NODE_PATCH, "tags", "[\"java\"]");

            mvc.perform(json(patch(API + "/nodes/" + nodeId), body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ROADMAP_PROPERTY_UNKNOWN"))
                    .andExpect(jsonPath("$.params.property").value("tags"));

            verifyNoInteractions(graphService);
        }
    }

    @Nested
    class NodeTypeOutsideTheCatalog {

        @Test
        void createIsRejectedListingTheAllowedTypes() throws Exception {
            String body = ClosedSchemaFixtures.NODE_REQUEST.replace("CONTENT", "BOSS");

            mvc.perform(json(post(API + "/sections/" + sectionId + "/nodes"), body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ROADMAP_NODE_TYPE_UNKNOWN"))
                    .andExpect(jsonPath("$.params.nodeType").value("BOSS"))
                    .andExpect(jsonPath("$.params.allowed").value(containsString("EXAM")))
                    .andExpect(jsonPath("$.params.allowed").value(not(containsString("START"))));

            verifyNoInteractions(graphService);
        }

        @Test
        void changingTheTypeIsRejected() throws Exception {
            mvc.perform(json(patch(API + "/nodes/" + nodeId), "{\"type\":\"QUIZ\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ROADMAP_NODE_TYPE_UNKNOWN"))
                    .andExpect(jsonPath("$.params.nodeType").value("QUIZ"));

            verifyNoInteractions(graphService);
        }
    }

    @Nested
    class FreeFieldInAUnit {

        @Test
        void createIsRejected() throws Exception {
            String body = ClosedSchemaFixtures.withField(ClosedSchemaFixtures.SECTION_REQUEST, "color", "\"azul\"");

            mvc.perform(json(post(API + "/courses/" + courseId + "/sections"), body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ROADMAP_PROPERTY_UNKNOWN"))
                    .andExpect(jsonPath("$.params.property").value("color"));

            verifyNoInteractions(graphService);
        }

        @Test
        void partialEditIsRejected() throws Exception {
            String body = ClosedSchemaFixtures.withField(ClosedSchemaFixtures.SECTION_PATCH, "tags", "[]");

            mvc.perform(json(patch(API + "/sections/" + sectionId), body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ROADMAP_PROPERTY_UNKNOWN"))
                    .andExpect(jsonPath("$.params.property").value("tags"));

            verifyNoInteractions(graphService);
        }

        @Test
        void aCamelCaseFieldCountsAsFree() throws Exception {
            mvc.perform(json(put(API + "/sections/" + sectionId), "{\"name\":\"Fundamentos\",\"sortOrder\":1}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ROADMAP_PROPERTY_UNKNOWN"))
                    .andExpect(jsonPath("$.params.property").value("sortOrder"));

            verifyNoInteractions(graphService);
        }
    }

    @Nested
    class AllowedBodies {

        @Test
        void personalizingNameAndDescriptionReachesTheService() throws Exception {
            when(graphService.cohortOfNode(nodeId)).thenReturn(courseId);
            when(ownership.isOwner(professorId, courseId)).thenReturn(true);
            when(graphService.patchNode(eq(nodeId), any(NodePatch.class), eq(professorId)))
                    .thenReturn(savedNode("Variables y tipos", "Primer contacto"));

            mvc.perform(json(patch(API + "/nodes/" + nodeId), ClosedSchemaFixtures.NODE_PATCH))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.name").value("Variables y tipos"))
                    .andExpect(jsonPath("$.data.description").value("Primer contacto"));

            verify(graphService).patchNode(eq(nodeId), any(NodePatch.class), eq(professorId));
        }

        @Test
        void brokenJsonKeepsTheGenericCode() throws Exception {
            mvc.perform(json(patch(API + "/nodes/" + nodeId), "{\"name\":"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("BAD_REQUEST"));

            verifyNoInteractions(graphService);
        }
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.with(professor()).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private RequestPostProcessor professor() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professorId.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }

    private NodeResponse savedNode(String name, String description) {
        NodeRequest data = new NodeRequest(NodeType.CONTENT,name,1,null,true,LivesPolicy.STANDARD,null,description,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null);
        return new NodeResponse(nodeId, PrerequisiteMode.AND, List.of(), true, null, false, true, data, null, null,
                false, null, null, null, null, false);
    }
}
