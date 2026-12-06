package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.models.NodeType;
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

import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-32.3 (HU-41 CA2): guardar un nodo con PUT sin {@code lives_policy} no le borra
 * la política de vidas; si viene, se aplica la pedida.
 */
@SpringBootTest
class NodeLivesPolicyKeptTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID challenge = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED",
                        NodeType.PRACTICAL_CHALLENGE, professor)));
    }

    @Test
    void renamingWithoutLivesPolicyKeepsTheCurrentOne() throws Exception {
        String node = newNode("\"RECOVERY\"");

        mvc.perform(put(API + "/nodes/" + node).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(nodeBody("renamed", null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lives_policy").value("RECOVERY"));
    }

    @Test
    void puttingALivesPolicyReplacesTheCurrentOne() throws Exception {
        String node = newNode("\"RECOVERY\"");
        // Otro nodo del roadmap conserva la recuperación: cambiarla está permitido.
        anotherRecoveryNode();

        mvc.perform(put(API + "/nodes/" + node).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(nodeBody("renamed", "\"LLM\"")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lives_policy").value("LLM"));
    }

    private String newNode(String livesPolicy) throws Exception {
        String section = create(API + "/courses/" + course + "/sections", "{\"name\":\"Unidad\",\"sort_order\":1}");
        return create(API + "/sections/" + section + "/nodes", nodeBody("n", livesPolicy));
    }

    /**
     * Un segundo nodo de recuperación en otra unidad, para que el roadmap
     * nunca quede sin ninguno (v1.13).
     */
    private void anotherRecoveryNode() throws Exception {
        String section = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Recuperación\",\"sort_order\":2}");
        create(API + "/sections/" + section + "/nodes", nodeBody("recovery", "\"RECOVERY\""));
    }

    private String nodeBody(String prefix, String livesPolicy) {
        String policy = livesPolicy == null ? "" : ",\"lives_policy\":" + livesPolicy;
        return "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"" + prefix + "-" + UUID.randomUUID()
                + "\",\"sort_order\":1,\"challenge_id\":\"" + challenge + "\",\"mandatory\":false" + policy + "}";
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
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
