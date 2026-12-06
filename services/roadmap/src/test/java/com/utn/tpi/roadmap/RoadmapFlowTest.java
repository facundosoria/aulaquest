package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.clients.motor.MotorAttemptStakesClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.entities.NodePrerequisiteEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodePrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.ProgressService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class RoadmapFlowTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ProgressService progressService;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private NodePrerequisiteRepository prerequisites;

    @Autowired
    private CompletedNodeRepository completedNodes;

    private MockMvc mvc;

    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Vidas del Inventario; el gate las consulta para los nodos STANDARD. */
    @MockitoBean
    private InventoryClient inventory;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    /** El próximo intento común arriesga una vida en los escenarios de este flujo. */
    @MockitoBean
    private MotorAttemptStakesClient attemptStakes;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        RoadmapTestSupport.allowTestOrganization(ownership);
        lenient().when(inventory.fetchLives(any(), any()))
                .thenReturn(new StudentLives(course, student, 3, 0));
        lenient().when(motorCatalog.findChallenge(any()))
                .thenReturn(Optional.of(challengeDetail(NodeType.PRACTICAL_CHALLENGE)));
        lenient().when(attemptStakes.lifeAtStake(any(), any(), any())).thenReturn(List.of(true));
    }

    /** Detalle de desafío del profesor, publicado y del tipo indicado. */
    private MotorChallengeDetail challengeDetail(NodeType type) {
        return new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED", type, professor);
    }

    /** Fija un detalle teórico para el desafío indicado (el default es práctico). */
    private void stubChallenge(UUID challengeId, NodeType type) {
        lenient().when(motorCatalog.findChallenge(challengeId)).thenReturn(Optional.of(challengeDetail(type)));
    }

    @Test
    void xpAndLivesCircuitWithPrerequisites() throws Exception {
        String s1 = create(API + "/courses/" + course + "/sections", "{\"name\":\"Intro\",\"sort_order\":1}");
        String s2 = create(API + "/courses/" + course + "/sections", "{\"name\":\"OOP\",\"sort_order\":2}");
        UUID d1 = UUID.randomUUID();
        UUID d2 = UUID.randomUUID();
        stubChallenge(d2, NodeType.THEORETICAL_CHALLENGE);
        String n1 = create(API + "/sections/" + s1 + "/nodes", node("PRACTICAL_CHALLENGE", d1, false));
        String n2 = create(API + "/sections/" + s2 + "/nodes", node("THEORETICAL_CHALLENGE", d2, false));
        String recovery = create(API + "/sections/" + s1 + "/nodes",
                node("PRACTICAL_CHALLENGE", UUID.randomUUID(), true));
        enroll(student, 3);
        mvc.perform(get(API + "/courses/" + course).with(actingAs("STUDENT", student)))
                .andExpect(jsonPath("$.data.sections[0].nodes[*].prerequisite_mode").value(hasItem("AND")))
                .andExpect(jsonPath("$.data.sections[0].nodes[*].type").value(hasItem("PRACTICAL_CHALLENGE")))
                .andExpect(jsonPath("$.data.sections[0].nodes[*].lives_policy").value(hasItem("RECOVERY")));

        start(n1).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(true))
                .andExpect(jsonPath("$.data.challenge_id").value(d1.toString()))
                .andExpect(jsonPath("$.data.attempt_type").value("NORMAL"));
        // Sin aristas, el nodo 2 está abierto: los prerrequisitos solo bloquean si existen.
        start(n2).andExpect(status().isOk()).andExpect(jsonPath("$.data.eligible").value(true));

        // Con arista n2 → n1 (AND por defecto), el nodo 2 exige haber superado el 1.
        addPrerequisite(n2, n1);
        start(n2).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false))
                .andExpect(jsonPath("$.data.reason").value("prerequisite_pending"));

        ChallengeResult passed = new ChallengeResult(course, student, d1, 500, true);
        UUID eventId = UUID.randomUUID();
        progressService.recordResult(eventId, passed);
        progressService.recordResult(eventId, passed); // duplicado at-least-once: no suma dos veces

        StudentCourseEntity state = studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow();
        assertEquals(500, state.getTotalXp());
        start(n2).andExpect(status().isOk()).andExpect(jsonPath("$.data.eligible").value(true));

        progressService.recordResult(UUID.randomUUID(),
                new ChallengeResult(course, student, d2, 0, false));
        // Inventario sin vidas libres: el nodo STANDARD se bloquea por no_lives (D-HU3-01)
        when(inventory.fetchLives(course, student)).thenReturn(new StudentLives(course, student, 0, 0));
        start(n2).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false))
                .andExpect(jsonPath("$.data.reason").value("no_lives"));
        start(recovery).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(true))
                .andExpect(jsonPath("$.data.attempt_type").value("LIVES"));
    }

    @Test
    void orModeOpensWithASingleSatisfiedPrerequisite() throws Exception {
        String s1 = create(API + "/courses/" + course + "/sections", "{\"name\":\"Intro\",\"sort_order\":1}");
        UUID d1 = UUID.randomUUID();
        UUID d2 = UUID.randomUUID();
        UUID d3 = UUID.randomUUID();
        stubChallenge(d2, NodeType.THEORETICAL_CHALLENGE);
        stubChallenge(d3, NodeType.THEORETICAL_CHALLENGE);
        // /rules solo admite elementos obligatorios como prerrequisitos.
        String n1 = create(API + "/sections/" + s1 + "/nodes", mandatoryNode("PRACTICAL_CHALLENGE", d1));
        String n2 = create(API + "/sections/" + s1 + "/nodes", node("THEORETICAL_CHALLENGE", d2, false));
        String n3 = create(API + "/sections/" + s1 + "/nodes", mandatoryNode("THEORETICAL_CHALLENGE", d3));
        addPrerequisite(n2, n1);
        addPrerequisite(n2, n3);
        enroll(student, 3);

        progressService.recordResult(UUID.randomUUID(),
                new ChallengeResult(course, student, d1, 100, true));
        // AND por defecto: falta el 3, sigue bloqueado.
        start(n2).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false))
                .andExpect(jsonPath("$.data.reason").value("prerequisite_pending"));

        mvc.perform(patch(API + "/nodes/" + n2 + "/rules").with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"OR\",\"prerequisite_node_ids\":[\""
                                + n1 + "\",\"" + n3 + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mode").value("OR"));

        // OR: con el 1 superado alcanza.
        start(n2).andExpect(status().isOk()).andExpect(jsonPath("$.data.eligible").value(true));
    }

    @Test
    void securitySoftDeleteAndReadOnly() throws Exception {
        mvc.perform(get(API + "/courses/" + course)).andExpect(status().isUnauthorized());
        mvc.perform(post(API + "/courses/" + course + "/sections").with(actingAs("STUDENT", student))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Extra\",\"sort_order\":1}"))
                .andExpect(status().isForbidden());
        mvc.perform(get(API + "/courses/" + course).with(actingAs("STUDENT", student))
                        .header("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value(containsString("no tiene roadmap")))
                .andExpect(jsonPath("$.trace_id").value("4bf92f3577b34da6a3ce929d0e0e4736"));
        mvc.perform(post(API + "/courses/" + course + "/sections").with(actingAs("ADMIN", professor))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"sort_order\":1}"))
                .andExpect(status().isBadRequest());

        String s1 = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Intro\",\"sort_order\":1}");
        String n1 = create(API + "/sections/" + s1 + "/nodes", node("CONTENT", null, false));
        mvc.perform(delete(API + "/nodes/" + n1).with(actingAs("PROFESSOR", professor)))
                .andExpect(status().isNoContent());
        enroll(student, 3);
        mvc.perform(get(API + "/courses/" + course).with(actingAs("STUDENT", student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[0].nodes.length()").value(2));

        RoadmapEntity roadmap = roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow();
        roadmap.setArchived(true);
        roadmaps.save(roadmap);
        mvc.perform(put(API + "/sections/" + s1).with(actingAs("ADMIN", professor))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Other\",\"sort_order\":1}"))
                .andExpect(status().isConflict());
    }

    @Test
    void createsEveryNodeType() throws Exception {
        // T-01.2: CRUD de cada tipo de nodo (los desafíos ya se cubren en los otros tests).
        String section = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Intro\",\"sort_order\":1}");
        create(API + "/sections/" + section + "/nodes",
                "{\"type\":\"UNIT\",\"name\":\"unit\",\"sort_order\":1,\"lives_policy\":\"STANDARD\"}");
        create(API + "/sections/" + section + "/nodes",
                "{\"type\":\"CONTENT\",\"name\":\"content\",\"sort_order\":2,\"lives_policy\":\"STANDARD\"}");
        create(API + "/sections/" + section + "/nodes",
                "{\"type\":\"EXAM\",\"name\":\"exam\",\"sort_order\":3,\"lives_policy\":\"STANDARD\",\"time_limit_minutes\":30}");
        enroll(student, 3);

        mvc.perform(get(API + "/courses/" + course).with(actingAs("STUDENT", student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[0].nodes[*].type")
                        .value(hasItem("UNIT")))
                .andExpect(jsonPath("$.data.sections[0].nodes[*].type")
                        .value(hasItem("CONTENT")))
                .andExpect(jsonPath("$.data.sections[0].nodes[*].type")
                        .value(hasItem("EXAM")));
    }

    @Test
    void deletingASectionKeepsXpAndUnlocks() throws Exception {
        // G10-E1: dar de baja con alumnos avanzando no quita XP ni desbloqueos.
        String section = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Intro\",\"sort_order\":1}");
        UUID challenge = UUID.randomUUID();
        String node = create(API + "/sections/" + section + "/nodes",
                node("PRACTICAL_CHALLENGE", challenge, false));
        enroll(student, 3);
        progressService.recordResult(UUID.randomUUID(),
                new ChallengeResult(course, student, challenge, 500, true));

        mvc.perform(delete(API + "/sections/" + section).with(actingAs("PROFESSOR", professor)))
                .andExpect(status().isNoContent());

        StudentCourseEntity state =
                studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow();
        assertEquals(500, state.getTotalXp());
        assertFalse(completedNodes.existsByStudentIdAndNodeId(student, UUID.fromString(node)));
        mvc.perform(get(API + "/courses/" + course).with(actingAs("STUDENT", student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections.length()").value(0));
    }

    @Test
    void softDeletedEdgeIsIgnored() throws Exception {
        // T-01.2: la arista dada de baja no cuenta (baja lógica, RF-NFR-01).
        String section = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Intro\",\"sort_order\":1}");
        String node = create(API + "/sections/" + section + "/nodes",
                node("PRACTICAL_CHALLENGE", UUID.randomUUID(), false));
        String prerequisite = create(API + "/sections/" + section + "/nodes",
                node("PRACTICAL_CHALLENGE", UUID.randomUUID(), false));
        NodePrerequisiteEntity edge = new NodePrerequisiteEntity();
        edge.setNodeId(UUID.fromString(node));
        edge.setPrerequisiteNodeId(UUID.fromString(prerequisite));
        edge = prerequisites.save(edge);

        assertEquals(1, prerequisites.findByNodeId(UUID.fromString(node)).size());
        edge.softDelete();
        prerequisites.save(edge);

        assertTrue(prerequisites.findByNodeId(UUID.fromString(node)).isEmpty());
    }

    @Test
    void serviceIdentityCannotAccessUserEndpoints() throws Exception {
        mvc.perform(get(API + "/courses/" + course)
                        .header("X-Principal-Type", "service").header("X-Organization-Id", com.utn.tpi.roadmap.support.TestOrganization.ID.toString())
                        .header("X-Service-Id", "challenge-service")
                        .header("X-Service-Scopes", "roadmap.gate.read"))
                .andExpect(status().isForbidden());
        mvc.perform(get(API + "/courses/" + course)
                        .with(actingAs("STUDENT", student))
                        .header("X-Request-Id", "request-t-01-7"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.trace_id").value("request-t-01-7"));
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs("PROFESSOR", professor))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private ResultActions start(String nodeId) throws Exception {
        return mvc.perform(get(API + "/courses/" + course + "/students/" + student + "/nodes/" + nodeId
                + "/eligibility").with(actingAsService()));
    }

    private void addPrerequisite(String nodeId, String prerequisiteNodeId) {
        NodePrerequisiteEntity edge = new NodePrerequisiteEntity();
        edge.setNodeId(UUID.fromString(nodeId));
        edge.setPrerequisiteNodeId(UUID.fromString(prerequisiteNodeId));
        prerequisites.save(edge);
    }

    private void enroll(UUID studentId, int lives) {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(studentId);
        state.setActive(true);
        state.setLives(lives);
        studentCourses.save(state);
    }

    private static String node(String type, UUID challengeId, boolean recovery) {
        return node(type, challengeId, recovery, false);
    }

    private static String node(String type, UUID challengeId, boolean recovery, boolean mandatory) {
        String challenge = challengeId == null ? "null" : "\"" + challengeId + "\"";
        return "{\"type\":\"" + type + "\",\"name\":\"node-" + UUID.randomUUID() + "\",\"sort_order\":1" + (mandatory ? ",\"mandatory\":true" : "")
                + ",\"challenge_id\":" + challenge + ",\"lives_policy\":\"" + (recovery ? "RECOVERY" : "STANDARD") + "\"}";
    }

    private static String mandatoryNode(String type, UUID challengeId) {
        return node(type, challengeId, false, true);
    }

    /** Headers que inyecta el Gateway. */
    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return RoadmapTestSupport.actingAs(role, userId);
    }

    /** Identidad técnica inyectada por Gateway; el Motor consulta el gate. */
    private static RequestPostProcessor actingAsService() {
        return request -> {
            request.addHeader("X-Principal-Type", "service");
            request.addHeader("X-Organization-Id", com.utn.tpi.roadmap.support.TestOrganization.ID.toString());
            request.addHeader("X-Service-Id", "challenge-service");
            request.addHeader("X-Service-Scopes", "roadmap.gate.read");
            return request;
        };
    }
}
