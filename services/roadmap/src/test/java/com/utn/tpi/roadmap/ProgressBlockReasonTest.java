package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.models.NodeType;
import java.util.Optional;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.clients.motor.MotorAttemptStakesClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.GateService;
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

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-14, T-14.1: el {@code blockReason} que sale por HTTP en el progreso
 * general, con base real, y su coincidencia con el reason del gate.
 */
@SpringBootTest
class ProgressBlockReasonTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private GateService gate;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    @MockitoBean
    private InventoryClient inventory;

    /** El Motor confirma que los desafíos comunes todavía arriesgan vidas. */
    @MockitoBean
    private MotorAttemptStakesClient attemptStakes;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private String section;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED",
                        NodeType.PRACTICAL_CHALLENGE, professor)));
        lenient().when(attemptStakes.lifeAtStake(any(), any(), any())).thenReturn(List.of(true));
        livesAre(2, 0);
    }

    @Test
    void enabledNodeComesWithAnExplicitNullReason() throws Exception {
        String challenge = createChallenge("STANDARD");
        enroll();

        Map<String, Object> node = nodeOf(challenge);

        assertEquals("enabled", node.get("status"));
        assertTrue(node.containsKey("block_reason"), "el campo debe estar siempre presente");
        assertNull(node.get("block_reason"));
    }

    @Test
    void completedNodeHasNoReasonEvenWithoutLives() throws Exception {
        String challenge = createChallenge("STANDARD");
        enroll();
        livesAre(0, 0);
        completedNodes.save(
                CompletedNodeEntity.builder().studentId(student).nodeId(UUID.fromString(challenge)).build());

        Map<String, Object> node = nodeOf(challenge);

        assertEquals("completed", node.get("status"));
        assertNull(node.get("block_reason"));
    }

    @Test
    void zeroCurrentLivesBlocksStandardChallengesButNotRecoveryOnes() throws Exception {
        String standard = createChallenge("STANDARD");
        String recovery = createChallenge("RECOVERY");
        enroll();
        livesAre(0, 0);

        assertEquals("locked", nodeOf(standard).get("status"));
        assertEquals("no_lives", nodeOf(standard).get("block_reason"));
        assertEquals("enabled", nodeOf(recovery).get("status"));
        assertNull(nodeOf(recovery).get("block_reason"));
    }

    @Test
    void allLivesReservedBlockStandardAndRecoveryForDifferentReasons() throws Exception {
        String standard = createChallenge("STANDARD");
        String recovery = createChallenge("RECOVERY");
        enroll();
        livesAre(1, 1);

        assertEquals("locked", nodeOf(standard).get("status"));
        assertEquals("no_lives", nodeOf(standard).get("block_reason"));
        assertEquals("locked", nodeOf(recovery).get("status"));
        assertEquals("lives_available", nodeOf(recovery).get("block_reason"));
    }

    @Test
    void freeLivesEnableStandardChallengesAndBlockRecoveryOnes() throws Exception {
        String standard = createChallenge("STANDARD");
        String recovery = createChallenge("RECOVERY");
        enroll();
        livesAre(1, 0);

        assertEquals("enabled", nodeOf(standard).get("status"));
        assertNull(nodeOf(standard).get("block_reason"));
        assertEquals("locked", nodeOf(recovery).get("status"));
        assertEquals("lives_available", nodeOf(recovery).get("block_reason"));
    }

    @Test
    void pendingMandatoryReadingIsContentNotRead() throws Exception {
        create(API + "/sections/" + section() + "/nodes", "{\"type\":\"CONTENT\",\"name\":\"Reading\","
                + "\"sort_order\":1,\"mandatory\":true}");
        String challenge = createChallenge("STANDARD");
        enroll();

        assertNull(nodeOf(challenge).get("block_reason"));
    }

    @Test
    void pendingPrerequisiteIsPrerequisitePending() throws Exception {
        String first = createChallenge("STANDARD", true);
        String second = createChallenge("STANDARD");
        mvc.perform(post(API + "/nodes/" + second + "/prerequisites").with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"prerequisite_node_id\":\"" + first + "\"}"))
                .andExpect(status().isCreated());
        enroll();

        assertEquals("prerequisite_pending", nodeOf(second).get("block_reason"));
        assertNull(nodeOf(first).get("block_reason"));
    }

    @Test
    void unavailableNodeIsReportedWithoutBreakingTheList() throws Exception {
        String off = createChallenge("STANDARD");
        String on = createChallenge("STANDARD");
        enroll();
        mvc.perform(patch(API + "/nodes/" + off + "/availability").with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"available\":false}"))
                .andExpect(status().isOk());

        assertEquals("locked", nodeOf(off).get("status"));
        assertEquals("node_unavailable", nodeOf(off).get("block_reason"));
        assertEquals("enabled", nodeOf(on).get("status"));
    }

    @Test
    void archivedCourseBlocksEveryPendingNode() throws Exception {
        String challenge = createChallenge("STANDARD");
        enroll();
        RoadmapEntity roadmap = roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow();
        roadmap.setArchived(true);
        roadmaps.save(roadmap);

        assertEquals("course_archived", nodeOf(challenge).get("block_reason"));
    }

    @Test
    void progressReasonMatchesTheGateReasonOverHttpData() throws Exception {
        String challenge = createChallenge("STANDARD");
        enroll();
        for (int free : new int[] {0, 1}) {
            livesAre(free, 0);

            GateEvaluation expected = gate.evaluate(course, UUID.fromString(challenge), student);

            assertEquals(expected.eligible() ? null : expected.reason().value(),
                    nodeOf(challenge).get("block_reason"));
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> nodeOf(String nodeId) throws Exception {
        String body = mvc.perform(get(API + "/courses/" + course + "/students/" + student + "/progress")
                        .with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> found = JsonPath.read(body, "$.data.nodes[?(@.node_id=='" + nodeId + "')]");
        assertEquals(1, found.size());
        return found.get(0);
    }

    private void livesAre(int active, int reserved) {
        lenient().when(inventory.fetchLives(any(), any()))
                .thenAnswer(invocation -> new StudentLives(invocation.getArgument(0), invocation.getArgument(1),
                        active, reserved));
    }

    private void enroll() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(true);
        studentCourses.save(state);
    }

    private String createChallenge(String livesPolicy) throws Exception {
        return createChallenge(livesPolicy, false);
    }

    private String createChallenge(String livesPolicy, boolean mandatory) throws Exception {
        return create(API + "/sections/" + section() + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"Challenge-" + UUID.randomUUID()
                        + "\",\"sort_order\":2,\"mandatory\":" + mandatory
                        + ",\"challenge_id\":\"" + UUID.randomUUID()
                        + "\",\"lives_policy\":\"" + livesPolicy + "\"}");
    }

    private String section() throws Exception {
        if (section == null) {
            section = create(API + "/courses/" + course + "/sections", "{\"name\":\"Unit\",\"sort_order\":1}");
        }
        return section;
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    /** Headers que inyecta el Gateway. */
    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            return request;
        };
    }
}
