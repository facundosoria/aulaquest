package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseAiPolicyClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.AiMode;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeAttemptStartedRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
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

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * An attempt the Engine's gate approved (still open) freezes the AI settings of the node, and an
 * inheriting node sends no {@code ai_policy} in the gate.
 */
@SpringBootTest
class NodeAttemptStartLockTest {

    private static final String API = "/api/roadmap";

    private static final String TUTOR_BODY = "{\"uses_ai\":true,\"ai_mode\":\"TUTOR\"}";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private NodeAttemptStartedRepository started;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private CourseAiPolicyClient courseAiPolicy;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    @MockitoBean
    private InventoryClient inventory;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private final UUID challenge = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(courseAiPolicy.isAiEnabled(any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(challenge, "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, professor)));
        lenient().when(inventory.fetchLives(any(), any())).thenReturn(new StudentLives(course, student, 2, 0));
        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(course);
        enrollment.setStudentId(student);
        enrollment.setActive(true);
        studentCourses.save(enrollment);
    }

    @Test
    @DisplayName("an unlocked node accepts the edit; once the gate approves an open attempt PATCH answers 409")
    void gateApprovalFreezesTheNode() throws Exception {
        String node = createNode("STANDARD");
        mvc.perform(ai(node, TUTOR_BODY)).andExpect(status().isOk()).andExpect(jsonPath("$.data.ai_locked").value(false));
        assertThat(isLocked(node)).isFalse();

        mvc.perform(gate(node)).andExpect(status().isOk()).andExpect(jsonPath("$.data.eligible").value(true));

        assertThat(isLocked(node)).isTrue();
        mvc.perform(ai(node, "{\"uses_ai\":true,\"ai_mode\":\"AGENT\",\"agent_level\":\"ASSISTED\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_NODE_AI_LOCKED"));
        NodeEntity stored = nodes.findById(UUID.fromString(node)).orElseThrow();
        assertThat(stored.getAiMode()).isEqualTo(AiMode.TUTOR);
    }

    @Test
    @DisplayName("calling the gate repeatedly records the start once")
    void gateIsIdempotent() throws Exception {
        String node = createNode("STANDARD");

        for (int i = 0; i < 3; i++) {
            mvc.perform(gate(node)).andExpect(status().isOk());
        }

        assertThat(started.findAll().stream().filter(row -> row.getNodeId().toString().equals(node)).toList())
                .hasSize(1);
    }

    @Test
    @DisplayName("a recovery node records the start only when the gate approves it")
    void recoveryNodeRecordsOnApproval() throws Exception {
        String node = createNode("RECOVERY");
        when(inventory.fetchLives(course, student)).thenReturn(new StudentLives(course, student, 1, 0));

        mvc.perform(gate(node)).andExpect(jsonPath("$.data.eligible").value(false));
        assertThat(isLocked(node)).isFalse();

        when(inventory.fetchLives(course, student)).thenReturn(new StudentLives(course, student, 0, 0));
        mvc.perform(gate(node)).andExpect(jsonPath("$.data.eligible").value(true));
        mvc.perform(gate(node)).andExpect(jsonPath("$.data.eligible").value(true));

        assertThat(isLocked(node)).isTrue();
        assertThat(started.findNodeIdsByNodeIdIn(List.of(UUID.fromString(node)))).hasSize(1);
    }

    @Test
    @DisplayName("intent PREVIEW (or an unknown value) never locks; START and absent do, once")
    void onlyStartIntentRecords() throws Exception {
        String preview = createNode("STANDARD");
        mvc.perform(gate(preview).param("intent", "PREVIEW")).andExpect(status().isOk());
        mvc.perform(gate(preview).param("intent", "preview")).andExpect(status().isOk());
        mvc.perform(gate(preview).param("intent", "bogus")).andExpect(status().isOk());
        assertThat(isLocked(preview)).isFalse();

        String start = createNode("STANDARD");
        mvc.perform(gate(start).param("intent", "START")).andExpect(status().isOk());
        mvc.perform(gate(start)).andExpect(status().isOk());
        mvc.perform(gate(start).param("intent", "START")).andExpect(status().isOk());
        assertThat(isLocked(start)).isTrue();
        assertThat(started.findNodeIdsByNodeIdIn(List.of(UUID.fromString(start)))).hasSize(1);
    }

    @Test
    @DisplayName("the student pre-check never records a start")
    void studentPreCheckDoesNotLock() throws Exception {
        String node = createNode("STANDARD");

        mvc.perform(get(API + "/courses/" + course + "/nodes/" + node + "/eligibility").with(actingAsStudent()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(true));

        assertThat(isLocked(node)).isFalse();
    }

    @Test
    @DisplayName("an inheriting node sends no ai_policy; an override sends it; AI off sends NONE")
    void gateSendsAiPolicyOnlyForOverrides() throws Exception {
        String node = createNode("STANDARD");

        mvc.perform(gate(node))
                .andExpect(jsonPath("$.data.ai_allowed").value(true))
                .andExpect(jsonPath("$.data.ai_policy").value(nullValue()));

        setAi(node, true, AiMode.TUTOR);
        mvc.perform(gate(node)).andExpect(jsonPath("$.data.ai_policy").value("SOCRATIC_TUTOR"));

        setAi(node, false, null);
        mvc.perform(gate(node)).andExpect(jsonPath("$.data.ai_policy").value("NONE"));
    }

    private void setAi(String node, Boolean usesAi, AiMode mode) {
        NodeEntity entity = nodes.findById(UUID.fromString(node)).orElseThrow();
        entity.setUsesAi(usesAi);
        entity.setAiMode(mode);
        nodes.saveAndFlush(entity);
    }

    private boolean isLocked(String node) throws Exception {
        String body = mvc.perform(get(API + "/courses/" + course).with(actingAsProfessor()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<Boolean> flags = JsonPath.read(body, "$.data.sections[*].nodes[?(@.id=='" + node + "')].ai_locked");
        return flags.get(0);
    }

    private String createNode(String livesPolicy) throws Exception {
        String section = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Unit-" + UUID.randomUUID() + "\",\"sort_order\":1}");
        return create(API + "/sections/" + section + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID()
                        + "\",\"sort_order\":1,\"mandatory\":false,\"lives_policy\":\"" + livesPolicy
                        + "\",\"challenge_id\":\"" + challenge + "\"}");
    }

    private MockHttpServletRequestBuilder gate(String node) {
        return get(API + "/courses/" + course + "/students/" + student + "/nodes/" + node + "/eligibility")
                .with(actingAsService());
    }

    private MockHttpServletRequestBuilder ai(String node, String body) {
        return patch(API + "/nodes/" + node + "/ai").with(actingAsProfessor())
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAsProfessor())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private RequestPostProcessor actingAsProfessor() {
        return actingAs(Roles.COURSE_PROFESSOR, professor);
    }

    private RequestPostProcessor actingAsStudent() {
        return actingAs(Roles.STUDENT, student);
    }

    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }

    private static RequestPostProcessor actingAsService() {
        return request -> {
            request.addHeader("X-Principal-Type", "service");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-Service-Id", "challenge-service");
            request.addHeader("X-Service-Scopes", "roadmap.gate.read");
            return request;
        };
    }
}
