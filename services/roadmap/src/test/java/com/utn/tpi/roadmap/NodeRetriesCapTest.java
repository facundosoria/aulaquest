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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-41 CA2, T-32.4: el tope de reintentos sale de configuración externa
 * ({@code NODE_MAX_RETRIES}); por encima se rechaza con 400.
 */
@SpringBootTest(properties = "app.graph.node.max-retries=5")
class NodeRetriesCapTest {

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
        when(ownership.isInOrganization(any(UUID.class), eq(TestOrganization.ID))).thenReturn(true);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
    }

    @Test
    void acceptsTheConfiguredMaximum() throws Exception {
        UUID sectionId = createSection();

        mvc.perform(post(API + "/sections/" + sectionId + "/nodes").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(examNode("Examen", 5)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.allowed_retries").value(5));
    }

    @Test
    void rejectsMoreThanTheConfiguredMaximumOnCreate() throws Exception {
        UUID sectionId = createSection();

        mvc.perform(post(API + "/sections/" + sectionId + "/nodes").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(examNode("Examen", 6)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_RETRIES_OUT_OF_RANGE"))
                .andExpect(jsonPath("$.params.maxRetries").value(5));
    }

    @Test
    void rejectsMoreThanTheConfiguredMaximumOnPut() throws Exception {
        String nodeId = create();

        mvc.perform(put(API + "/nodes/" + nodeId).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(examNode("Examen", 6)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_RETRIES_OUT_OF_RANGE"))
                .andExpect(jsonPath("$.params.maxRetries").value(5));
    }

    @Test
    void acceptsTheConfiguredMaximumOnPatch() throws Exception {
        String nodeId = create();

        mvc.perform(patch(API + "/nodes/" + nodeId).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"allowed_retries\":5}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.allowed_retries").value(5));
    }

    @Test
    void rejectsMoreThanTheConfiguredMaximumOnPatch() throws Exception {
        String nodeId = create();

        mvc.perform(patch(API + "/nodes/" + nodeId).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"allowed_retries\":6}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_RETRIES_OUT_OF_RANGE"))
                .andExpect(jsonPath("$.params.maxRetries").value(5));
    }

    private UUID createSection() throws Exception {
        String body = mvc.perform(post(API + "/courses/" + course + "/sections").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Unidad\",\"sort_order\":1}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.data.id"));
    }

    private String create() throws Exception {
        UUID sectionId = createSection();
        String body = mvc.perform(post(API + "/sections/" + sectionId + "/nodes").with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(examNode("Examen", 1)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private static String examNode(String name, int retries) {
        return "{\"type\":\"EXAM\",\"name\":\"" + name + "-" + UUID.randomUUID()
                + "\",\"sort_order\":1,\"mandatory\":false,\"time_limit_minutes\":30,\"allowed_retries\":" + retries + "}";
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
