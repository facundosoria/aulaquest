package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.events.RoadmapEventListener;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.GateService;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.NodeEditLogService;
import com.utn.tpi.roadmap.services.ProgressService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.MessageSource;
import org.springframework.http.MediaType;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-32.1 (HU-01 CA8): el Motor da de baja un desafío ({@code CHALLENGE_ARCHIVED}) y Roadmap
 * marca como «desafío no disponible» los nodos que lo usan, una sola vez y sin tocar el progreso.
 */
@SpringBootTest
class ChallengeArchivedNodesTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private GraphService graph;

    @Autowired
    private GateService gate;

    @Autowired
    private ProgressService progressService;

    @Autowired
    private NodeEditLogService editLog;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MessageSource messages;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    @MockitoBean
    private InventoryClient inventory;

    private MockMvc mvc;

    private RoadmapEventListener listener;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private final UUID archived = UUID.randomUUID();

    private String section;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        // Con app.kafka.enabled=false no hay bean: se arma a mano con el grafo real.
        listener = new RoadmapEventListener(progressService, graph, objectMapper, messages);
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, professor)));
        lenient().when(inventory.fetchLives(any(), any())).thenAnswer(invocation ->
                new StudentLives(invocation.getArgument(0), invocation.getArgument(1), 2, 0));
        enroll();
    }

    @Test
    @DisplayName("el evento marca todos los nodos del desafío y deja los demás como estaban")
    void archivedChallengeMarksOnlyItsNodes() throws Exception {
        String first = createChallenge(archived);
        String second = createChallenge(archived);
        String other = createChallenge(UUID.randomUUID());

        receiveArchived(archived);

        assertMarked(first);
        assertMarked(second);
        assertTrue(nodes.findById(UUID.fromString(other)).orElseThrow().isAvailable());
        assertFalse(nodes.findById(UUID.fromString(other)).orElseThrow().isChallengeUnavailable());
    }

    @Test
    @DisplayName("el evento repetido marca una sola vez: un solo registro en el log del nodo")
    void repeatedEventMarksOnce() throws Exception {
        String node = createChallenge(archived);

        receiveArchived(archived);
        int logAfterFirst = editLog.entries(UUID.fromString(node)).size();
        receiveArchived(archived);

        assertMarked(node);
        assertEquals(1, logAfterFirst);
        assertEquals(1, editLog.entries(UUID.fromString(node)).size());
        assertEquals(0, graph.markChallengeUnavailable(archived, professor));
    }

    @Test
    @DisplayName("el gate da challenge_unavailable (200, no 403) y el progreso usa el mismo motivo")
    void gateAndProgressGiveAClearReason() throws Exception {
        String node = createChallenge(archived);

        receiveArchived(archived);

        GateEvaluation decision = gate.evaluate(course, UUID.fromString(node), student);
        assertFalse(decision.eligible());
        assertEquals(GateReason.CHALLENGE_UNAVAILABLE, decision.reason());
        assertEquals(archived, decision.challengeId());
        mvc.perform(get(API + "/courses/" + course + "/nodes/" + node + "/eligibility")
                        .with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reason").value("challenge_unavailable"));
        Map<String, Object> view = progressOf(node);
        assertEquals("locked", view.get("status"));
        assertEquals("challenge_unavailable", view.get("block_reason"));
    }

    @Test
    @DisplayName("no toca el progreso: el nodo ya superado sigue completado")
    void progressIsUntouched() throws Exception {
        String node = createChallenge(archived);
        completedNodes.save(CompletedNodeEntity.builder().studentId(student).nodeId(UUID.fromString(node)).build());

        receiveArchived(archived);

        assertTrue(completedNodes.existsByStudentIdAndNodeId(student, UUID.fromString(node)));
        assertEquals("completed", progressOf(node).get("status"));
    }

    @Test
    @DisplayName("el profesor ve la marca y, al cambiar el desafío, se borra; la disponibilidad la vuelve a encender él")
    void teacherSeesTheMarkAndReplacingTheChallengeClearsIt() throws Exception {
        String node = createChallenge(archived);
        receiveArchived(archived);

        mvc.perform(patch(API + "/nodes/" + node).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Renamed-" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.challenge_unavailable").value(true));

        mvc.perform(patch(API + "/nodes/" + node).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challenge_id\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.challenge_unavailable").value(false))
                .andExpect(jsonPath("$.data.available").value(false));
    }

    @Test
    @DisplayName("cambiar el desafío con PUT también borra la marca: el nodo no queda bloqueado para siempre")
    void replacingTheChallengeByPutClearsTheMark() throws Exception {
        String node = createChallenge(archived);
        receiveArchived(archived);

        mvc.perform(put(API + "/nodes/" + node).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"Replaced-" + UUID.randomUUID()
                                + "\",\"sort_order\":1,\"challenge_id\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.challenge_unavailable").value(false));

        assertFalse(nodes.findById(UUID.fromString(node)).orElseThrow().isChallengeUnavailable());
    }

    @Test
    @DisplayName("un PUT con el mismo desafío archivado no borra la marca")
    void putWithTheSameArchivedChallengeKeepsTheMark() throws Exception {
        String node = createChallenge(archived);
        receiveArchived(archived);

        mvc.perform(put(API + "/nodes/" + node).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"Same-" + UUID.randomUUID()
                                + "\",\"sort_order\":1,\"challenge_id\":\"" + archived + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.challenge_unavailable").value(true));
    }

    private void assertMarked(String nodeId) {
        var node = nodes.findById(UUID.fromString(nodeId)).orElseThrow();
        assertFalse(node.isAvailable(), "el nodo queda apagado como con el PATCH manual");
        assertTrue(node.isChallengeUnavailable());
    }

    private void receiveArchived(UUID challengeId) {
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "CHALLENGE_ARCHIVED",
                  "event_version": 1,
                  "timestamp": "2026-10-17T15:00:00Z",
                  "producer": "tema-03-challenges-service",
                  "payload": {
                    "challenge_id": "%s",
                    "archived_at": "2026-10-17T15:00:00Z",
                    "performed_by_user_id": "%s"
                  }
                }
                """.formatted(UUID.randomUUID(), challengeId, professor);
        listener.onChallengeClosureEvent(json, mock(Acknowledgment.class));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> progressOf(String nodeId) throws Exception {
        String body = mvc.perform(get(API + "/courses/" + course + "/students/" + student + "/progress")
                        .with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> found = JsonPath.read(body, "$.data.nodes[?(@.node_id=='" + nodeId + "')]");
        assertEquals(1, found.size());
        return found.get(0);
    }

    private void enroll() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(true);
        studentCourses.save(state);
    }

    private String createChallenge(UUID challengeId) throws Exception {
        return create(API + "/sections/" + section() + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"Challenge-" + UUID.randomUUID()
                        + "\",\"sort_order\":1,\"challenge_id\":\"" + challengeId + "\"}");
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
