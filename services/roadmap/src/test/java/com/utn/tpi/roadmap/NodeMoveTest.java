package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseMaterial;
import com.utn.tpi.roadmap.clients.courses.CoursesMaterialClient;
import com.utn.tpi.roadmap.clients.courses.MaterialPublicationStatus;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Mover un nodo a otra unidad del mismo roadmap (HU-01, T-01.2): reasigna la
 * unidad, lo ubica al final, registra la edición y rechaza la unidad de otro
 * roadmap y el movimiento que rompe el orden estricto del grafo.
 */
@SpringBootTest
class NodeMoveTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private SectionRepository sections;

    @MockitoBean
    private CoursesMaterialClient materialClient;

    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Catálogo del Motor, simulado: todo desafío es del profesor y está publicado. */
    @MockitoBean
    private MotorCatalogClient motorCatalog;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED",
                        NodeType.PRACTICAL_CHALLENGE, professor)));
    }

    @Test
    @DisplayName("mover a otra unidad reasigna la sección y deja el nodo al final")
    void movingANodePutsItAtTheEndOfTheDestinationUnit() throws Exception {
        String source = newSection(course, 1);
        String destination = newSection(course, 2);
        String moved = createNode(source, 1);
        createNode(destination, 1);

        mvc.perform(move(moved, destination)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(moved))
                .andExpect(jsonPath("$.data.section_id").value(destination));

        NodeEntity node = node(moved);
        assertEquals(UUID.fromString(destination), node.getSection().getId());
        assertEquals(2, node.getSortOrder());

        mvc.perform(get(API + "/nodes/" + moved + "/edit-log").with(actingAs()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].changed_fields").value(hasItem("sectionId")));
    }

    @Test
    @DisplayName("mover a una unidad de otro roadmap se rechaza con 400 y no cambia nada")
    void movingToAnotherRoadmapIsRejected() throws Exception {
        String source = newSection(course, 1);
        String moved = createNode(source, 1);
        String foreign = newSection(UUID.randomUUID(), 1);

        mvc.perform(move(moved, foreign))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_SECTION_INVALID"));

        assertEquals(UUID.fromString(source), node(moved).getSection().getId());
    }

    @Test
    @DisplayName("mover a una unidad inexistente responde 404 y no cambia nada")
    void movingToAnUnknownSectionIsNotFound() throws Exception {
        String source = newSection(course, 1);
        String moved = createNode(source, 1);

        mvc.perform(move(moved, UUID.randomUUID().toString()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROADMAP_SECTION_NOT_FOUND"));

        assertEquals(UUID.fromString(source), node(moved).getSection().getId());
    }

    @Test
    @DisplayName("mover antes de un prerrequisito se permite: el orden ya no condiciona las reglas")
    void movingBeforeItsPrerequisiteIsAllowed() throws Exception {
        String first = newSection(course, 1);
        String later = newSection(course, 3);
        String prerequisite = createNode(later, 1);
        String moved = createNode(later, 2);
        givePrerequisite(moved, prerequisite);

        mvc.perform(move(moved, first)).andExpect(status().isOk());

        assertEquals(UUID.fromString(first), node(moved).getSection().getId());
    }

    @Test
    @DisplayName("mover dejando un dependiente antes del nodo se permite")
    void movingAfterItsDependentIsAllowed() throws Exception {
        String source = newSection(course, 1);
        String destination = newSection(course, 2);
        String moved = createNode(source, 1);
        String dependent = createNode(destination, 1);
        givePrerequisite(dependent, moved);

        mvc.perform(move(moved, destination)).andExpect(status().isOk());

        assertEquals(UUID.fromString(destination), node(moved).getSection().getId());
    }

    @Test
    @DisplayName("respuestas de lectura y edición confirman la sección dueña")
    void readsAndEditsReturnTheOwningSection() throws Exception {
        String unit = newSection(course, 1);
        String nodeId = createNode(unit, 1);
        mvc.perform(patch(API + "/nodes/" + nodeId).with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Editado\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.section_id").value(unit));
        mvc.perform(put(API + "/nodes/" + nodeId).with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"Editado\","
                                + "\"sort_order\":1,\"challenge_id\":\"" + UUID.randomUUID()
                                + "\",\"mandatory\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.section_id").value(unit));
        mvc.perform(get(API + "/courses/" + course).with(actingAs()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id == '" + nodeId + "')].section_id")
                        .value(hasItem(unit)));
    }

    @Test
    @DisplayName("mover contenido vinculado valida destino antes de persistir")
    void linkedMaterialMoveValidatesDestination() throws Exception {
        String source = newSection(course, 1);
        String destination = newSection(course, 2);
        String content = create(API + "/sections/" + source + "/nodes",
                "{\"type\":\"CONTENT\",\"name\":\"Material\",\"sort_order\":1,\"mandatory\":true}");
        UUID materialId = UUID.randomUUID();
        NodeEntity linked = node(content);
        linked.setContentId(materialId);
        nodes.saveAndFlush(linked);
        mvc.perform(move(content, destination)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_CONTENT_SECTION_NOT_SYNCED"));
        assertEquals(UUID.fromString(source), node(content).getSection().getId());

        UUID external = UUID.randomUUID();
        var destinationEntity = sections.findById(UUID.fromString(destination)).orElseThrow();
        destinationEntity.setCourseSectionId(external);
        sections.saveAndFlush(destinationEntity);
        lenient().when(materialClient.materialOf(any(), any())).thenReturn(List.of(
                new CourseMaterial(materialId, external, "Material", "TEXT",
                        MaterialPublicationStatus.PUBLISHED, null, null)));
        mvc.perform(move(content, destination)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.section_id").value(destination));
        assertEquals(UUID.fromString(destination), node(content).getSection().getId());
    }

    private NodeEntity node(String nodeId) {
        return nodes.findById(UUID.fromString(nodeId)).orElseThrow();
    }

    private void givePrerequisite(String nodeId, String prerequisiteId) throws Exception {
        mvc.perform(patch(API + "/nodes/" + nodeId + "/rules").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"AND\",\"prerequisite_node_ids\":[\"" + prerequisiteId + "\"]}"))
                .andExpect(status().isOk());
    }

    private MockHttpServletRequestBuilder move(String nodeId, String sectionId) {
        return patch(API + "/nodes/" + nodeId + "/section").with(actingAs())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"section_id\":\"" + sectionId + "\"}");
    }

    private String newSection(UUID courseCohortId, int sortOrder) throws Exception {
        return create(API + "/courses/" + courseCohortId + "/sections",
                "{\"name\":\"Unit-" + UUID.randomUUID() + "\",\"sort_order\":" + sortOrder + "}");
    }

    private String createNode(String sectionId, int sortOrder) throws Exception {
        return create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID()
                        + "\",\"sort_order\":" + sortOrder + ",\"challenge_id\":\"" + UUID.randomUUID()
                        + "\",\"lives_policy\":\"STANDARD\",\"mandatory\":true}");
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        if (url.contains("/nodes")) {
            String sectionId = url.substring(url.indexOf("/sections/") + "/sections/".length(),
                    url.lastIndexOf("/nodes"));
            assertEquals(sectionId, JsonPath.read(body, "$.data.section_id"));
        }
        return JsonPath.read(body, "$.data.id");
    }

    private RequestPostProcessor actingAs() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professor.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }
}
