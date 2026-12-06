package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-43: campo {@code icon_key} del nodo. T-43.1 (migración, campo y validación contra
 * el catálogo cerrado, {@link com.utn.tpi.roadmap.models.IconKey}) y T-43.2 (expuesto en
 * {@code NodeResponse} del grafo, sin consultas extra). Usa un examen: el ícono solo va en
 * desafíos y exámenes (T-32.5), y el examen no necesita un desafío del Motor.
 */
@SpringBootTest
class NodeIconKeyTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @MockitoBean
    private CohortOwnershipClient ownership;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
    }

    @Test
    void createsANodeWithAnIconKeyFromTheCatalog() throws Exception {
        UUID sectionId = createSection();

        String body = mvc.perform(post(API + "/sections/" + sectionId + "/nodes").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(examNode("GENERIC_SWORD")))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertEquals("GENERIC_SWORD", JsonPath.read(body, "$.data.icon_key"));
    }

    @Test
    void rejectsAnIconKeyOutsideTheCatalog() throws Exception {
        UUID sectionId = createSection();

        mvc.perform(post(API + "/sections/" + sectionId + "/nodes").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(examNode("NOT_A_REAL_ICON")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void withoutAnIconKeyTheNodeHasNoneChosen() throws Exception {
        UUID sectionId = createSection();

        String body = mvc.perform(post(API + "/sections/" + sectionId + "/nodes").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(examNode(null)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertNull(JsonPath.read(body, "$.data.icon_key"));
    }

    @Test
    void patchingWithAnIconKeyFromTheCatalogSavesIt() throws Exception {
        String nodeId = create(examNode(null));

        mvc.perform(patch(API + "/nodes/" + nodeId).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"icon_key\":\"GENERIC_STAR\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.icon_key").value("GENERIC_STAR"));
    }

    @Test
    void patchingWithAnIconKeyOutsideTheCatalogIsRejected() throws Exception {
        String nodeId = create(examNode(null));

        mvc.perform(patch(API + "/nodes/" + nodeId).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"icon_key\":\"NOT_A_REAL_ICON\"}"))
                .andExpect(status().isBadRequest());
    }

    /** T-43.2: el grafo que lee el recorrido trae el ícono en la misma consulta. */
    @Test
    void theRoadmapGraphIncludesTheIconKeyOfEachNode() throws Exception {
        String nodeId = create(examNode("GENERIC_GEM"));

        mvc.perform(get(API + "/courses/" + course).with(professor()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id == '" + nodeId + "')].icon_key")
                        .value("GENERIC_GEM"));
    }

    private UUID createSection() throws Exception {
        String body = mvc.perform(post(API + "/courses/" + course + "/sections").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Unidad\",\"sort_order\":1}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.data.id"));
    }

    private String create(String nodeJson) throws Exception {
        UUID sectionId = createSection();
        String body = mvc.perform(post(API + "/sections/" + sectionId + "/nodes").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(nodeJson))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private static String examNode(String iconKey) {
        String icon = iconKey == null ? "null" : "\"" + iconKey + "\"";
        return "{\"type\":\"EXAM\",\"name\":\"Examen-" + UUID.randomUUID()
                + "\",\"sort_order\":1,\"mandatory\":false,\"time_limit_minutes\":30,\"icon_key\":" + icon + "}";
    }

    private RequestPostProcessor professor() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professor.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }
}
