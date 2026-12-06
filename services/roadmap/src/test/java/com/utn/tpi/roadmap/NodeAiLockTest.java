package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseAiPolicyClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.support.TestOrganization;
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

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The AI settings of a node freeze once a student has closed an attempt on it. */
@SpringBootTest
class NodeAiLockTest {

    private static final String API = "/api/roadmap";

    private static final String AI_BODY = "{\"uses_ai\":true,\"ai_mode\":\"AGENT\",\"agent_level\":\"ASSISTED\"}";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private XpMovementRepository movements;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private CourseAiPolicyClient courseAiPolicy;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID challenge = UUID.randomUUID();

    private String node;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(courseAiPolicy.isAiEnabled(any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(challenge, "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, professor)));
        String section = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Unit-" + UUID.randomUUID() + "\",\"sort_order\":1}");
        node = create(API + "/sections/" + section + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID()
                        + "\",\"sort_order\":1,\"mandatory\":false,\"lives_policy\":\"STANDARD\""
                        + ",\"challenge_id\":\"" + challenge + "\"}");
    }

    @Test
    @DisplayName("a node with no closed attempt is unlocked and accepts the edit")
    void unlockedNodeAcceptsTheEdit() throws Exception {
        mvc.perform(ai(AI_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ai_locked").value(false));
    }

    @Test
    @DisplayName("a closed attempt freezes the node: PATCH answers 409 node.ai-locked and stores nothing")
    void closedAttemptRejectsTheEdit() throws Exception {
        mvc.perform(ai("{\"uses_ai\":true,\"ai_mode\":\"TUTOR\"}")).andExpect(status().isOk());
        closeAnAttempt();

        mvc.perform(ai(AI_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_AI_LOCKED"));

        NodeEntity stored = nodes.findById(UUID.fromString(node)).orElseThrow();
        assertThat(stored.getAiMode()).isEqualTo(com.utn.tpi.roadmap.models.AiMode.TUTOR);
        assertThat(stored.getAgentLevel()).isNull();
    }

    @Test
    @DisplayName("the roadmap read flags only the node that has attempts")
    void roadmapReadCarriesTheFlag() throws Exception {
        mvc.perform(get(API + "/courses/" + course).with(actingAs()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id=='" + node + "')].ai_locked").value(false));

        closeAnAttempt();

        mvc.perform(get(API + "/courses/" + course).with(actingAs()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id=='" + node + "')].ai_locked").value(true));
    }

    private void closeAnAttempt() {
        movements.saveAndFlush(XpMovementEntity.builder()
                .eventId(UUID.randomUUID())
                .courseCohortId(course)
                .studentId(UUID.randomUUID())
                .challengeId(challenge)
                .nodeId(UUID.fromString(node))
                .xp(0)
                .build());
    }

    private MockHttpServletRequestBuilder ai(String body) {
        return patch(API + "/nodes/" + node + "/ai").with(actingAs())
                .contentType(MediaType.APPLICATION_JSON).content(body);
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
