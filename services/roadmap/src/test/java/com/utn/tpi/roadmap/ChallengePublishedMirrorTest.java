package com.utn.tpi.roadmap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogUnavailableException;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.events.RoadmapEventListener;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.ChallengePublicationService;
import com.utn.tpi.roadmap.services.GateService;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.ProgressService;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.MessageSource;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * El nodo se enciende cuando su desafío se publica: {@code available} es solo la intención del
 * profesor, {@code challenge_published} espeja al Motor y el nodo abre con ambos. El evento
 * {@code CHALLENGE_PUBLISHED}, el gate y el barrido llegan al mismo cambio compare-and-set.
 * Base real (Flyway en H2); el Motor, un doble de Mockito cuyo estado se fija por desafío.
 */
@SpringBootTest
@DisplayName("Espejo challenge_published del desafío")
class ChallengePublishedMirrorTest {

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
    private ChallengePublicationService publication;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private StudentCourseRepository studentCourses;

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

    /** Estado del desafío en el Motor, por id; lo que no está acá se conoce como PUBLISHED. */
    private final Map<UUID, String> motorStatus = new java.util.concurrent.ConcurrentHashMap<>();

    /** Desafíos cuya consulta al Motor falla, como si no respondiera. */
    private final Set<UUID> motorDown = new HashSet<>();

    private String section;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        listener = new RoadmapEventListener(progressService, graph, objectMapper, messages);
        ReflectionTestUtils.setField(listener, "challengePublication", publication);
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenAnswer(invocation -> {
            UUID id = invocation.getArgument(0);
            if (motorDown.contains(id)) {
                throw new MotorCatalogUnavailableException(new IllegalStateException("Motor offline"));
            }
            return Optional.of(new MotorChallengeDetail(id, motorStatus.getOrDefault(id, "PUBLISHED"),
                    NodeType.PRACTICAL_CHALLENGE, professor));
        });
        lenient().when(inventory.fetchLives(any(), any())).thenAnswer(invocation ->
                new StudentLives(invocation.getArgument(0), invocation.getArgument(1), 2, 0));
        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(course);
        enrollment.setStudentId(student);
        enrollment.setActive(true);
        studentCourses.save(enrollment);
    }

    @Test
    @DisplayName("un desafío en borrador crea el nodo encendido y sin publicar, y el gate responde 403")
    void gateRespondsNotPublished_when_theNodeIsOnAndTheChallengeIsDraft() throws Exception {
        UUID challenge = draft();
        String node = createNode(challenge);

        assertTrue(entity(node).isAvailable());
        assertFalse(entity(node).isChallengePublished());
        ApiException blocked = assertThrows(ApiException.class, () -> gate.evaluate(course, id(node), student));
        assertEquals(HttpStatus.FORBIDDEN.value(), blocked.getStatusCode().value());
        assertEquals("node.challenge-not-published", blocked.getMessageKey());
        mvc.perform(get(API + "/courses/" + course + "/nodes/" + node + "/eligibility")
                        .with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("el progreso del alumno lo muestra bloqueado con challenge_not_published")
    void progressBlocksWithTheNewReason() throws Exception {
        String node = createNode(draft());

        Map<String, Object> view = progressOf(node);

        assertEquals("locked", view.get("status"));
        assertEquals("challenge_not_published", view.get("block_reason"));
    }

    @Test
    @DisplayName("el evento CHALLENGE_PUBLISHED enciende el nodo y el gate lo deja entrar")
    void publishedEventOpensTheNode() throws Exception {
        UUID challenge = draft();
        String node = createNode(challenge);

        receivePublished(challenge);

        assertTrue(entity(node).isChallengePublished());
        assertTrue(entity(node).isAvailable());
        GateEvaluation decision = gate.evaluate(course, id(node), student);
        assertTrue(decision.eligible());
    }

    @Test
    @DisplayName("el evento repetido no cambia nada y los nodos de otros desafíos no se tocan")
    void publishedEventIsIdempotentAndScoped() throws Exception {
        UUID challenge = draft();
        UUID other = draft();
        String node = createNode(challenge);
        String untouched = createNode(other);

        receivePublished(challenge);
        receivePublished(challenge);

        assertTrue(entity(node).isChallengePublished());
        assertFalse(entity(untouched).isChallengePublished());
        assertEquals(0, publication.markPublished(challenge));
    }

    @Test
    @DisplayName("publicar no enciende un nodo que el profesor apagó")
    void publishingDoesNotOverrideTheTeacherIntent() throws Exception {
        UUID challenge = draft();
        String node = createNode(challenge);
        mvc.perform(patch(API + "/nodes/" + node + "/availability").with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"available\":false}"))
                .andExpect(status().isOk());

        receivePublished(challenge);

        assertTrue(entity(node).isChallengePublished());
        assertFalse(entity(node).isAvailable());
        ApiException blocked = assertThrows(ApiException.class, () -> gate.evaluate(course, id(node), student));
        assertEquals("node.unavailable", blocked.getMessageKey());
    }

    @Test
    @DisplayName("un evento perdido no deja trabado el nodo: el gate relee al Motor y lo enciende")
    void gateReconcilesWithTheMotor_when_theEventWasLost() throws Exception {
        UUID challenge = draft();
        String node = createNode(challenge);
        motorStatus.put(challenge, "PUBLISHED");

        GateEvaluation decision = gate.evaluate(course, id(node), student);

        assertTrue(decision.eligible());
        assertTrue(entity(node).isChallengePublished());
    }

    @Test
    @DisplayName("si el Motor no responde o sigue en borrador, el gate no abre el nodo")
    void gateKeepsTheNodeClosed_when_theMotorIsDownOrStillDraft() throws Exception {
        UUID challenge = draft();
        String node = createNode(challenge);
        motorDown.add(challenge);

        assertEquals("node.challenge-not-published",
                assertThrows(ApiException.class, () -> gate.evaluate(course, id(node), student)).getMessageKey());
        motorDown.clear();
        assertEquals("node.challenge-not-published",
                assertThrows(ApiException.class, () -> gate.evaluate(course, id(node), student)).getMessageKey());
        assertFalse(entity(node).isChallengePublished());
    }

    @Test
    @DisplayName("compare-and-set: no marca un desafío que el profesor acaba de cambiar")
    void flipNeverMarksASwappedChallenge() throws Exception {
        UUID observed = draft();
        UUID swapped = draft();
        String node = createNode(observed);
        NodeEntity stale = entity(node);
        mvc.perform(patch(API + "/nodes/" + node).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"challenge_id\":\"" + swapped + "\"}"))
                .andExpect(status().isOk());
        motorStatus.put(observed, "PUBLISHED");

        assertFalse(publication.confirmPublished(stale));

        assertFalse(entity(node).isChallengePublished());
        assertEquals(0, publication.markPublished(observed));
        assertEquals(1, publication.markPublished(swapped));
        assertTrue(entity(node).isChallengePublished());
    }

    @Test
    @DisplayName("el evento de un desafío archivado no enciende nodos dados de baja")
    void publishedEventSkipsArchivedChallengeNodes() throws Exception {
        UUID challenge = draft();
        String node = createNode(challenge);
        graph.markChallengeUnavailable(challenge, professor);

        receivePublished(challenge);

        assertFalse(entity(node).isChallengePublished());
        assertTrue(entity(node).isChallengeUnavailable());
    }

    @Test
    @DisplayName("el barrido marca los publicados y un fallo del Motor en un nodo no corta a los demás")
    void sweepFlipsPublishedAndIsolatesFailures() throws Exception {
        UUID failing = draft();
        UUID stillDraft = draft();
        UUID nowPublished = draft();
        String failingNode = createNode(failing);
        String draftNode = createNode(stillDraft);
        String publishedNode = createNode(nowPublished);
        motorDown.add(failing);
        motorStatus.put(nowPublished, "PUBLISHED");

        int flipped = publication.sweepCurrentOrganization(1000);

        assertTrue(flipped >= 1);
        assertTrue(entity(publishedNode).isChallengePublished());
        assertFalse(entity(draftNode).isChallengePublished());
        assertFalse(entity(failingNode).isChallengePublished());
        assertNotNull(entity(draftNode).getChallengePublishedCheckedAt());
        assertNull(entity(failingNode).getChallengePublishedCheckedAt());
    }

    @Test
    @DisplayName("el nodo que falló por un error transitorio se reintenta en el próximo barrido")
    void sweepRetriesNodesThatFailedTransiently() throws Exception {
        UUID challenge = draft();
        String node = createNode(challenge);
        motorStatus.put(challenge, "PUBLISHED");
        motorDown.add(challenge);

        publication.sweepCurrentOrganization(1000);
        assertFalse(entity(node).isChallengePublished());
        assertNull(entity(node).getChallengePublishedCheckedAt());

        motorDown.remove(challenge);
        publication.sweepCurrentOrganization(1000);

        assertTrue(entity(node).isChallengePublished());
    }

    @Test
    @DisplayName("el barrido revisa primero a los menos revisados: un borrador permanente no acapara el lote")
    void sweepOrdersTheLeastRecentlyCheckedFirst() throws Exception {
        String neverChecked = createNode(draft());
        String checkedLongAgo = createNode(draft());
        String checkedJustNow = createNode(draft());
        stamp(checkedJustNow, Instant.parse("2026-11-17T10:00:00Z"));
        stamp(checkedLongAgo, Instant.parse("2026-01-01T10:00:00Z"));
        Set<UUID> mine = Set.of(id(neverChecked), id(checkedLongAgo), id(checkedJustNow));

        List<UUID> order = nodes.findUnpublishedForSweep(TestOrganization.ID, PageRequest.of(0, 5000)).stream()
                .map(row -> (UUID) row[0]).filter(mine::contains).toList();

        assertEquals(List.of(id(neverChecked), id(checkedLongAgo), id(checkedJustNow)), order);
    }

    @Test
    @DisplayName("el lote del barrido se acota y deja a los demás para la próxima pasada")
    void sweepHonoursTheBatchSize() throws Exception {
        createNode(draft());
        createNode(draft());

        List<Object[]> batch = nodes.findUnpublishedForSweep(TestOrganization.ID, PageRequest.of(0, 1));

        assertEquals(1, batch.size());
    }

    @Test
    @DisplayName("los conteos y el avance ignoran un nodo encendido cuyo desafío sigue en borrador")
    void countsIgnoreUnpublishedNodes() throws Exception {
        UUID challenge = draft();
        String node = createNode(challenge);
        UUID sectionId = entity(node).getSection().getId();

        assertEquals(0, countOf(sectionId));
        receivePublished(challenge);
        assertEquals(1, countOf(sectionId));
    }

    @Test
    @DisplayName("el roadmap expone challenge_published aparte de available")
    void roadmapExposesTheMirror() throws Exception {
        String node = createNode(draft());

        String body = mvc.perform(get(API + "/courses/" + course).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        List<Boolean> published = JsonPath.read(body,
                "$.data.sections[*].nodes[?(@.id == '" + node + "')].challenge_published");
        List<Boolean> available = JsonPath.read(body,
                "$.data.sections[*].nodes[?(@.id == '" + node + "')].available");
        assertEquals(List.of(false), published);
        assertEquals(List.of(true), available);
    }

    @Test
    @DisplayName("la recuperación no reutiliza un desafío en borrador")
    void recoveryIsNotStartableOnADraftChallenge() throws Exception {
        UUID challenge = draft();
        String node = createNode(challenge);

        assertFalse(com.utn.tpi.roadmap.services.recovery.RecoveryStartability.isStartable(entity(node)));
        receivePublished(challenge);
        assertTrue(com.utn.tpi.roadmap.services.recovery.RecoveryStartability.isStartable(entity(node)));
    }

    private long countOf(UUID sectionId) {
        return nodes.countAvailableBySection(course).stream()
                .filter(row -> sectionId.equals(row[0])).mapToLong(row -> (Long) row[1]).sum();
    }

    private UUID draft() {
        UUID challenge = UUID.randomUUID();
        motorStatus.put(challenge, "DRAFT");
        return challenge;
    }

    private void stamp(String nodeId, Instant checkedAt) {
        NodeEntity node = entity(nodeId);
        node.setChallengePublishedCheckedAt(checkedAt);
        nodes.save(node);
    }

    private NodeEntity entity(String nodeId) {
        return nodes.findById(id(nodeId)).orElseThrow();
    }

    private static UUID id(String nodeId) {
        return UUID.fromString(nodeId);
    }

    private void receivePublished(UUID challengeId) {
        String json = """
                {
                  "event_id": "%s",
                  "event_type": "CHALLENGE_PUBLISHED",
                  "event_version": 1,
                  "timestamp": "2026-11-17T15:00:00Z",
                  "producer": "tema-03-challenges-service",
                  "payload": {
                    "challenge_id": "%s",
                    "organization_id": "%s",
                    "published_at": "2026-11-17T15:00:00Z"
                  }
                }
                """.formatted(UUID.randomUUID(), challengeId, TestOrganization.ID);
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

    private String createNode(UUID challengeId) throws Exception {
        String body = mvc.perform(post(API + "/sections/" + section() + "/nodes")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"Challenge-" + UUID.randomUUID()
                                + "\",\"sort_order\":1,\"challenge_id\":\"" + challengeId + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.available").value(true))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private String section() throws Exception {
        if (section == null) {
            String body = mvc.perform(post(API + "/courses/" + course + "/sections")
                            .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Unit\",\"sort_order\":1}"))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            section = JsonPath.read(body, "$.data.id");
        }
        return section;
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
