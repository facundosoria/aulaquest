package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseAiPolicyClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.models.AgentLevel;
import com.utn.tpi.roadmap.models.AiMode;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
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
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Contract 02: every valid and invalid example of {@code PATCH /nodes/{nodeId}/ai}, and the policy read. */
@SpringBootTest
class NodeAiModeContractTest {

    private static final String API = "/api/roadmap";

    private static final String CODE = "$.code";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private NodeRepository nodes;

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
    @DisplayName("TUTOR is stored and echoed without an agent level")
    void storesTutor() throws Exception {
        mvc.perform(ai("{\"uses_ai\":true,\"ai_mode\":\"TUTOR\",\"agent_level\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.uses_ai").value(true))
                .andExpect(jsonPath("$.data.ai_mode").value("TUTOR"))
                .andExpect(jsonPath("$.data.agent_level").doesNotExist());
        assertStored(true, AiMode.TUTOR, null);
    }

    @Test
    @DisplayName("AGENT with ASSISTED and with AGENTIC is stored and echoed")
    void storesAgentLevels() throws Exception {
        mvc.perform(ai("{\"uses_ai\":true,\"ai_mode\":\"AGENT\",\"agent_level\":\"ASSISTED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ai_mode").value("AGENT"))
                .andExpect(jsonPath("$.data.agent_level").value("ASSISTED"));
        assertStored(true, AiMode.AGENT, AgentLevel.ASSISTED);

        mvc.perform(ai("{\"uses_ai\":true,\"ai_mode\":\"AGENT\",\"agent_level\":\"AGENTIC\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.agent_level").value("AGENTIC"));
        assertStored(true, AiMode.AGENT, AgentLevel.AGENTIC);
    }

    @Test
    @DisplayName("turning the AI off or inheriting clears the mode and the level")
    void offAndInheritClearTheSettings() throws Exception {
        mvc.perform(ai("{\"uses_ai\":true,\"ai_mode\":\"AGENT\",\"agent_level\":\"AGENTIC\"}"))
                .andExpect(status().isOk());

        mvc.perform(ai("{\"uses_ai\":false,\"ai_mode\":null,\"agent_level\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.uses_ai").value(false))
                .andExpect(jsonPath("$.data.ai_mode").doesNotExist());
        assertStored(false, null, null);

        mvc.perform(ai("{\"uses_ai\":true,\"ai_mode\":\"AGENT\",\"agent_level\":\"AGENTIC\"}"))
                .andExpect(status().isOk());
        mvc.perform(ai("{\"uses_ai\":null,\"ai_mode\":null,\"agent_level\":null}")).andExpect(status().isOk());
        assertStored(null, null, null);

        mvc.perform(ai("{\"uses_ai\":false}")).andExpect(status().isOk());
        assertStored(false, null, null);
    }

    @Test
    @DisplayName("an explicit ai_mode null with uses_ai true is node.ai-mode-required")
    void explicitNullModeIsRequired() throws Exception {
        rejected("{\"uses_ai\":true,\"ai_mode\":null}", "ROADMAP_NODE_AI_MODE_REQUIRED");
    }

    @Test
    @DisplayName("the old body {uses_ai:true} stores TUTOR on a node with no mode")
    void absentModeDefaultsToTutor() throws Exception {
        mvc.perform(ai("{\"uses_ai\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ai_mode").value("TUTOR"));
        assertStored(true, AiMode.TUTOR, null);
    }

    @Test
    @DisplayName("an absent ai_mode keeps the stored mode and level")
    void absentModeKeepsTheStoredSettings() throws Exception {
        mvc.perform(ai("{\"uses_ai\":true,\"ai_mode\":\"AGENT\",\"agent_level\":\"AGENTIC\"}"))
                .andExpect(status().isOk());

        mvc.perform(ai("{\"uses_ai\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ai_mode").value("AGENT"))
                .andExpect(jsonPath("$.data.agent_level").value("AGENTIC"));
        assertStored(true, AiMode.AGENT, AgentLevel.AGENTIC);

        mvc.perform(ai("{\"uses_ai\":true,\"agent_level\":\"ASSISTED\"}")).andExpect(status().isOk());
        assertStored(true, AiMode.AGENT, AgentLevel.ASSISTED);

        mvc.perform(ai("{\"uses_ai\":false}")).andExpect(status().isOk());
        mvc.perform(ai("{\"uses_ai\":true}")).andExpect(status().isOk());
        assertStored(true, AiMode.TUTOR, null);
    }

    @Test
    @DisplayName("AGENT without agent_level is node.agent-level-required")
    void levelIsRequiredForAgent() throws Exception {
        rejected("{\"uses_ai\":true,\"ai_mode\":\"AGENT\"}", "ROADMAP_NODE_AGENT_LEVEL_REQUIRED");
    }

    @Test
    @DisplayName("TUTOR with an agent_level is node.agent-level-not-allowed")
    void tutorTakesNoLevel() throws Exception {
        rejected("{\"uses_ai\":true,\"ai_mode\":\"TUTOR\",\"agent_level\":\"ASSISTED\"}",
                "ROADMAP_NODE_AGENT_LEVEL_NOT_ALLOWED");
        rejected("{\"uses_ai\":false,\"agent_level\":\"ASSISTED\"}", "ROADMAP_NODE_AGENT_LEVEL_NOT_ALLOWED");
    }

    @Test
    @DisplayName("an ai_mode without uses_ai true is node.ai-mode-not-allowed")
    void modeNeedsTheFlagOn() throws Exception {
        rejected("{\"uses_ai\":false,\"ai_mode\":\"TUTOR\"}", "ROADMAP_NODE_AI_MODE_NOT_ALLOWED");
        rejected("{\"uses_ai\":null,\"ai_mode\":\"AGENT\"}", "ROADMAP_NODE_AI_MODE_NOT_ALLOWED");
    }

    @Test
    @DisplayName("an unknown ai_mode is node.ai-mode-invalid")
    void modeMustBeInTheCatalog() throws Exception {
        rejected("{\"uses_ai\":true,\"ai_mode\":\"COPILOT\"}", "ROADMAP_NODE_AI_MODE_INVALID");
        rejected("{\"uses_ai\":true,\"ai_mode\":7}", "ROADMAP_NODE_AI_MODE_INVALID");
    }

    @Test
    @DisplayName("an unknown agent_level is node.agent-level-invalid")
    void levelMustBeInTheCatalog() throws Exception {
        rejected("{\"uses_ai\":true,\"ai_mode\":\"AGENT\",\"agent_level\":\"FULL\"}",
                "ROADMAP_NODE_AGENT_LEVEL_INVALID");
    }

    @Test
    @DisplayName("a rejected PATCH leaves the stored settings untouched")
    void rejectionKeepsTheStoredValue() throws Exception {
        mvc.perform(ai("{\"uses_ai\":true,\"ai_mode\":\"AGENT\",\"agent_level\":\"ASSISTED\"}"))
                .andExpect(status().isOk());

        rejected("{\"uses_ai\":true,\"ai_mode\":\"AGENT\"}", "ROADMAP_NODE_AGENT_LEVEL_REQUIRED");

        assertStored(true, AiMode.AGENT, AgentLevel.ASSISTED);
    }

    @Test
    @DisplayName("the node ai-policy read exposes ai_policy next to ai_allowed")
    void policyReadCarriesTheAiPolicy() throws Exception {
        when(courseAiPolicy.isAiEnabled(course)).thenReturn(true);
        mvc.perform(ai("{\"uses_ai\":true,\"ai_mode\":\"AGENT\",\"agent_level\":\"AGENTIC\"}"))
                .andExpect(status().isOk());

        mvc.perform(policy())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ai_allowed").value(true))
                .andExpect(jsonPath("$.data.ai_policy").value("AGENT"));

        mvc.perform(ai("{\"uses_ai\":true,\"ai_mode\":\"TUTOR\"}")).andExpect(status().isOk());
        mvc.perform(policy()).andExpect(jsonPath("$.data.ai_policy").value("SOCRATIC_TUTOR"));

        mvc.perform(ai("{\"uses_ai\":null}")).andExpect(status().isOk());
        // Inherit resolves nothing here: the challenge's tutor decides, in the Engine.
        mvc.perform(policy()).andExpect(jsonPath("$.data.ai_policy").value(org.hamcrest.Matchers.nullValue()));

        mvc.perform(ai("{\"uses_ai\":false}")).andExpect(status().isOk());
        mvc.perform(policy())
                .andExpect(jsonPath("$.data.ai_allowed").value(false))
                .andExpect(jsonPath("$.data.ai_policy").value("NONE"));
    }

    @Test
    @DisplayName("a cohort with the AI off reads NONE whatever the node asks")
    void policyReadIsNoneWhenTheCohortIsOff() throws Exception {
        mvc.perform(ai("{\"uses_ai\":true,\"ai_mode\":\"AGENT\",\"agent_level\":\"ASSISTED\"}"))
                .andExpect(status().isOk());
        when(courseAiPolicy.isAiEnabled(course)).thenReturn(false);

        mvc.perform(policy())
                .andExpect(jsonPath("$.data.ai_allowed").value(false))
                .andExpect(jsonPath("$.data.ai_policy").value("NONE"));
    }

    private void rejected(String body, String code) throws Exception {
        mvc.perform(ai(body)).andExpect(status().isBadRequest()).andExpect(jsonPath(CODE).value(code));
    }

    private void assertStored(Boolean usesAi, AiMode mode, AgentLevel level) {
        NodeEntity stored = nodes.findById(UUID.fromString(node)).orElseThrow();
        assertThat(stored.getUsesAi()).isEqualTo(usesAi);
        assertThat(stored.getAiMode()).isEqualTo(mode);
        assertThat(stored.getAgentLevel()).isEqualTo(level);
    }

    private MockHttpServletRequestBuilder ai(String body) {
        return patch(API + "/nodes/" + node + "/ai").with(actingAs())
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletRequestBuilder policy() {
        return get(API + "/courses/" + course + "/nodes/" + node + "/ai-policy").with(actingAs());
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

    @Test
    @DisplayName("turning the AI on or setting a mode is 409 when Courses has not enabled the AI")
    void rejectsAiOnWhenTheCohortHasNoAi() throws Exception {
        when(courseAiPolicy.isAiEnabled(course)).thenReturn(false);

        mvc.perform(ai("{\"uses_ai\":true,\"ai_mode\":\"TUTOR\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_AI_NOT_AVAILABLE"));
        // Apagar y heredar nunca se rechazan.
        mvc.perform(ai("{\"uses_ai\":false}")).andExpect(status().isOk());
        mvc.perform(ai("{\"uses_ai\":null}")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("an unreachable Courses fails closed with 503 on an AI write")
    void failsClosedWhenCoursesIsDown() throws Exception {
        when(courseAiPolicy.isAiEnabled(course))
                .thenThrow(new com.utn.tpi.roadmap.clients.courses.CourseAiPolicyUnavailableException(
                        new IllegalStateException("down")));

        mvc.perform(ai("{\"uses_ai\":true,\"ai_mode\":\"TUTOR\"}"))
                .andExpect(status().isServiceUnavailable());
        mvc.perform(ai("{\"uses_ai\":false}")).andExpect(status().isOk());
    }
}
