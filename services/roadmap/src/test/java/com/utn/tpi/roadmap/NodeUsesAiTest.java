package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.courses.CourseAiPolicyClient;
import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.repositories.NodeRepository;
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
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Marca de IA por nodo: se prende y se apaga con su propio PATCH, queda en el
 * log de edición, responde 404 si el nodo no existe y no se acepta en el inicio
 * ni en el fin de la unidad, que no son desafíos.
 */
@SpringBootTest
class NodeUsesAiTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private NodeRepository nodes;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private CourseAiPolicyClient courseAiPolicy;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(courseAiPolicy.isAiEnabled(any())).thenReturn(true);
    }

    @Test
    @DisplayName("el nodo nace sin IA y el PATCH la prende y la apaga")
    void turnsTheAiFlagOnAndOff() throws Exception {
        String section = newSection(1);
        String node = createContentNode(section, 1);

        assertNotEquals(Boolean.TRUE, node(node).getUsesAi());

        mvc.perform(ai(node, true)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.uses_ai").value(true));
        assertEquals(Boolean.TRUE, node(node).getUsesAi());

        mvc.perform(ai(node, false)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.uses_ai").value(false));
        assertNotEquals(Boolean.TRUE, node(node).getUsesAi());

        mvc.perform(get(API + "/nodes/" + node + "/edit-log").with(actingAs()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].changed_fields").value(hasItem("usesAi")));
    }

    @Test
    @DisplayName("un PATCH sin uses_ai responde 400 y no borra la marca")
    void patchWithoutTheFlagIsRejected() throws Exception {
        String section = newSection(1);
        String node = createContentNode(section, 1);
        mvc.perform(ai(node, true)).andExpect(status().isOk());

        mvc.perform(patch(API + "/nodes/" + node + "/ai").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_AI_FLAG_REQUIRED"));

        assertEquals(Boolean.TRUE, node(node).getUsesAi());
    }

    @Test
    @DisplayName("uses_ai null explícito vuelve a heredar")
    void explicitNullGivesTheDecisionBack() throws Exception {
        String section = newSection(1);
        String node = createContentNode(section, 1);
        mvc.perform(ai(node, true)).andExpect(status().isOk());

        mvc.perform(patch(API + "/nodes/" + node + "/ai").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"uses_ai\":null}"))
                .andExpect(status().isOk());

        assertNull(node(node).getUsesAi());
    }

    @Test
    @DisplayName("un nodo inexistente responde 404 con el código del catálogo")
    void unknownNodeIsNotFound() throws Exception {
        mvc.perform(ai(UUID.randomUUID().toString(), true))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_NOT_FOUND"));
    }

    @Test
    @DisplayName("el inicio de la unidad no acepta la marca y no cambia nada")
    void boundaryNodesDoNotTakeTheFlag() throws Exception {
        String section = newSection(1);
        String start = boundary(section, "START");

        mvc.perform(ai(start, true))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_BOUNDARY_FIXED"));

        assertNotEquals(Boolean.TRUE, node(start).getUsesAi());
    }

    private NodeEntity node(String nodeId) {
        return nodes.findById(UUID.fromString(nodeId)).orElseThrow();
    }

    private MockHttpServletRequestBuilder ai(String nodeId, boolean usesAi) {
        return patch(API + "/nodes/" + nodeId + "/ai").with(actingAs())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"uses_ai\":" + usesAi + (usesAi ? ",\"ai_mode\":\"TUTOR\"" : "") + "}");
    }

    private String boundary(String sectionId, String type) throws Exception {
        String roadmap = mvc.perform(get(API + "/courses/" + course).with(actingAs()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> unitNodes = JsonPath.read(roadmap,
                "$.data.sections[?(@.id == '" + sectionId + "')].nodes[0]");
        return unitNodes.stream()
                .filter(node -> type.equals(node.get("type")))
                .map(node -> (String) node.get("id"))
                .findFirst()
                .orElseThrow();
    }

    private String newSection(int sortOrder) throws Exception {
        return create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Unit-" + UUID.randomUUID() + "\",\"sort_order\":" + sortOrder + "}");
    }

    private String createContentNode(String sectionId, int sortOrder) throws Exception {
        return create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"CONTENT\",\"name\":\"n-" + UUID.randomUUID()
                        + "\",\"sort_order\":" + sortOrder + ",\"mandatory\":false,"
                        + "\"lives_policy\":\"STANDARD\"}");
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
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
