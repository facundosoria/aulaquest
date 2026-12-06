package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.models.NodeType;
import java.util.Optional;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.common.security.Roles;
import org.junit.jupiter.api.BeforeEach;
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
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-13: cada nodo de las respuestas del editor trae {@code prerequisiteNodeIds}, para que el
 * front muestre las aristas que ya existen. Cubre el roadmap completo, la lista vacía, el
 * reemplazo de reglas, el prerrequisito dado de baja y las respuestas de nodo y de sección.
 */
@SpringBootTest
class NodePrerequisiteIdsTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    private MockMvc mvc;

    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Catálogo del Motor, simulado: todo desafío es del profesor y está publicado. */
    @MockitoBean
    private MotorCatalogClient motorCatalog;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private String section;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED",
                        NodeType.PRACTICAL_CHALLENGE, professor)));
        section = create(API + "/courses/" + course + "/sections", "{\"name\":\"Unit\",\"sort_order\":1}");
    }

    @Test
    void theRoadmapListsThePrerequisitesOfEachNode() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        mvc.perform(rules(c, "OR", a, b)).andExpect(status().isOk());

        List<String> found = prerequisitesInRoadmap(c);
        assertEquals(2, found.size());
        assertEquals(Set.of(a, b), Set.copyOf(found));
    }

    @Test
    void aNodeWithoutPrerequisitesHasAnEmptyList() throws Exception {
        String a = newNode();

        assertEquals(List.of(), prerequisitesInRoadmap(a));
    }

    @Test
    void replacedPrerequisitesNoLongerAppear() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        mvc.perform(rules(c, "AND", a)).andExpect(status().isOk());

        mvc.perform(rules(c, "AND", b)).andExpect(status().isOk());

        assertEquals(List.of(b), prerequisitesInRoadmap(c));
    }

    @Test
    void aDeletedPrerequisiteNoLongerAppears() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        mvc.perform(rules(c, "OR", a, b)).andExpect(status().isOk());

        mvc.perform(delete(API + "/nodes/" + a).with(actingAs(Roles.COURSE_PROFESSOR)))
                .andExpect(status().isNoContent());

        assertEquals(List.of(b), prerequisitesInRoadmap(c));
    }

    @Test
    void editingANodeAnswersItsCurrentPrerequisites() throws Exception {
        String a = newNode();
        String b = newNode();
        mvc.perform(rules(b, "AND", a)).andExpect(status().isOk());

        mvc.perform(patch(API + "/nodes/" + b).with(actingAs(Roles.COURSE_PROFESSOR))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Renamed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Renamed"))
                .andExpect(jsonPath("$.data.prerequisite_node_ids[0]").value(a));
    }

    @Test
    void editingASectionAnswersThePrerequisitesOfItsNodes() throws Exception {
        String a = newNode();
        String b = newNode();
        mvc.perform(rules(b, "AND", a)).andExpect(status().isOk());

        mvc.perform(patch(API + "/sections/" + section).with(actingAs(Roles.COURSE_PROFESSOR))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Renamed unit\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nodes[?(@.id == '" + b + "')].prerequisite_node_ids[0]").value(a));
    }

    private List<String> prerequisitesInRoadmap(String nodeId) throws Exception {
        String body = mvc.perform(get(API + "/courses/" + course).with(actingAs(Roles.COURSE_PROFESSOR)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<List<String>> found = JsonPath.read(body,
                "$.data.sections[*].nodes[?(@.id == '" + nodeId + "')].prerequisite_node_ids");
        assertEquals(1, found.size());
        return found.get(0);
    }

    private MockHttpServletRequestBuilder rules(String nodeId, String mode, String... prerequisiteIds) {
        String ids = prerequisiteIds.length == 0 ? "" : "\"" + String.join("\",\"", prerequisiteIds) + "\"";
        return patch(API + "/nodes/" + nodeId + "/rules").with(actingAs(Roles.COURSE_PROFESSOR))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"mode\":\"" + mode + "\",\"prerequisite_node_ids\":[" + ids + "]}");
    }

    private String newNode() throws Exception {
        return create(API + "/sections/" + section + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID() + "\",\"sort_order\":1,\"challenge_id\":\""
                        + UUID.randomUUID() + "\",\"lives_policy\":\"STANDARD\",\"mandatory\":true}");
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs(Roles.COURSE_PROFESSOR))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    /** Headers injected by the Gateway. */
    private RequestPostProcessor actingAs(String role) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professor.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }
}
