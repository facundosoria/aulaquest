package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.models.NodeType;
import java.util.Optional;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-11, garantía de no retroactividad (RF-CFG-06): cambiar qué contenido es obligatorio
 * rige solo hacia adelante. Test de regresión compartido con HU-15: todas las lecturas del
 * estado que ve otro microservicio pasan por {@link GateService#evaluate}, el mismo método
 * que expone (o va a exponer, pendiente #9) el contrato de HU-15.
 * <ul>
 *   <li>Quien ya superó un nodo de la sección conserva ese registro al agregarse un
 *       contenido obligatorio nuevo.</li>
 *   <li>La regla nueva sí aplica hacia adelante: a un desafío todavía pendiente, aunque el
 *       alumno estuviera al día con la regla anterior.</li>
 *   <li>Desmarcar un contenido no borra lecturas ni nodos completados, y afloja el gate
 *       hacia adelante para lo pendiente.</li>
 *   <li>Una lectura registrada antes de que el contenido fuera obligatorio sigue contando
 *       cuando pasa a serlo (nada se invalida hacia atrás).</li>
 *   <li>Alternar el flag varias veces no duplica lecturas ni pierde el nodo completado.</li>
 *   <li>Un cambio rechazado (nodo que no es CONTENIDO) no altera nada.</li>
 * </ul>
 */
@SpringBootTest
class RequiredContentRetroactivityTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private GateService gate;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private ContentReadingRepository contentReadings;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private NodeRepository nodes;

    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Catálogo del Motor, simulado: todo desafío es del profesor y está publicado. */
    @MockitoBean
    private MotorCatalogClient motorCatalog;

    @MockitoBean
    private InventoryClient inventory;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private String section;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED",
                        NodeType.PRACTICAL_CHALLENGE, professor)));
        lenient().when(inventory.fetchLives(any(), any()))
                .thenAnswer(invocation -> new StudentLives(invocation.getArgument(0), invocation.getArgument(1),
                        2, 0));
    }

    @Test
    void aStudentWhoCompletedANodeKeepsItWhenANewMandatoryContentIsAdded() throws Exception {
        String oldMandatory = newContentNode();
        setMandatory(oldMandatory, true);
        String completedChallenge = newChallengeNode();
        UUID ana = enroll();
        read(oldMandatory, ana);
        complete(ana, completedChallenge);

        String newMandatory = newContentNode();
        setMandatory(newMandatory, true);

        assertTrue(completedNodes.existsByStudentIdAndNodeId(ana, UUID.fromString(completedChallenge)));
        assertTrue(contentReadings.findByStudentIdAndNodeId(ana, UUID.fromString(oldMandatory)).isPresent());
    }

    @Test
    void mandatoryReadingDoesNotBlockChallengeAttempts() throws Exception {
        String oldMandatory = newContentNode();
        setMandatory(oldMandatory, true);
        String pendingChallenge = newChallengeNode();
        UUID ana = enroll();
        read(oldMandatory, ana);
        assertNull(reasonFor(pendingChallenge, ana));

        String newMandatory = newContentNode();
        setMandatory(newMandatory, true);

        assertNull(reasonFor(pendingChallenge, ana));
    }

    @Test
    void unmarkingKeepsReadingsAndCompletedNodes() throws Exception {
        String content = newContentNode();
        setMandatory(content, true);
        String completedChallenge = newChallengeNode();
        String pendingChallenge = newChallengeNode();
        UUID ana = enroll();
        UUID bob = enroll();
        read(content, ana);
        complete(ana, completedChallenge);
        assertNull(reasonFor(pendingChallenge, bob));

        setMandatory(content, false);

        assertTrue(completedNodes.existsByStudentIdAndNodeId(ana, UUID.fromString(completedChallenge)));
        assertTrue(contentReadings.findByStudentIdAndNodeId(ana, UUID.fromString(content)).isPresent());
        assertNull(reasonFor(pendingChallenge, bob));
    }

    @Test
    void aReadingRecordedBeforeBecomingMandatoryStillCounts() throws Exception {
        String content = newContentNode();
        String challenge = newChallengeNode();
        UUID ana = enroll();
        read(content, ana);

        setMandatory(content, true);

        assertNull(reasonFor(challenge, ana));
    }

    @Test
    void togglingTheFlagRepeatedlyDoesNotDuplicateReadingsNorLoseTheCompletedNode() throws Exception {
        String content = newContentNode();
        String challenge = newChallengeNode();
        UUID ana = enroll();
        UUID bob = enroll();
        read(content, ana);
        complete(ana, challenge);

        setMandatory(content, true);
        setMandatory(content, false);
        setMandatory(content, true);

        assertEquals(1, contentReadings.countByStudentIdAndNodeId(ana, UUID.fromString(content)));
        assertTrue(completedNodes.existsByStudentIdAndNodeId(ana, UUID.fromString(challenge)));
        // Mandatory content alone blocks neither student from an independent challenge.
        String pending = newChallengeNode();
        assertNull(reasonFor(pending, ana));
        assertNull(reasonFor(pending, bob));
    }

    @Test
    void aRejectedChangeDoesNotAlterAnything() throws Exception {
        String challenge = newChallengeNode();

        mvc.perform(mandatory(challenge, true)).andExpect(status().isConflict());

        assertFalse(nodes.findById(UUID.fromString(challenge)).orElseThrow().isMandatory());
    }

    @Test
    void aChangeOnAnArchivedCourseDoesNotAlterAnything() throws Exception {
        String content = newContentNode();
        RoadmapEntity roadmap = roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow();
        roadmap.setArchived(true);
        roadmaps.save(roadmap);

        mvc.perform(mandatory(content, true)).andExpect(status().isConflict());

        // El curso archivado ya bloquea el gate por sí solo (COURSE_ARCHIVED); lo que
        // importa acá es que el PATCH rechazado no haya tocado el nodo.
        assertFalse(nodes.findById(UUID.fromString(content)).orElseThrow().isMandatory());
    }

    private GateReason reasonFor(String nodeId, UUID studentId) {
        return gate.evaluate(course, UUID.fromString(nodeId), studentId).reason();
    }

    private void setMandatory(String nodeId, boolean value) throws Exception {
        mvc.perform(mandatory(nodeId, value)).andExpect(status().isOk());
    }

    private MockHttpServletRequestBuilder mandatory(String nodeId, boolean value) {
        return patch(API + "/nodes/" + nodeId + "/mandatory").with(actingAs(Roles.COURSE_PROFESSOR, professor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"mandatory\":" + value + "}");
    }

    private void read(String nodeId, UUID studentId) throws Exception {
        mvc.perform(post(API + "/nodes/" + nodeId + "/read").with(actingAs(Roles.STUDENT, studentId)))
                .andExpect(status().isOk());
    }

    private void complete(UUID studentId, String nodeId) {
        completedNodes.save(CompletedNodeEntity.builder()
                .studentId(studentId).nodeId(UUID.fromString(nodeId)).build());
    }

    private UUID enroll() {
        UUID studentId = UUID.randomUUID();
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(studentId);
        state.setActive(true);
        state.setLives(3);
        studentCourses.save(state);
        return studentId;
    }

    private String newContentNode() throws Exception {
        return create("{\"type\":\"CONTENT\",\"name\":\"Reading-" + UUID.randomUUID()
                + "\",\"sort_order\":1,\"lives_policy\":\"STANDARD\","
                + "\"resource_url\":\"https://example.com/guia\",\"resource_type\":\"pdf\"}");
    }

    private String newChallengeNode() throws Exception {
        return create("{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"Challenge-" + UUID.randomUUID()
                + "\",\"sort_order\":2,\"challenge_id\":\"" + UUID.randomUUID() + "\",\"lives_policy\":\"STANDARD\"}");
    }

    private String create(String nodeJson) throws Exception {
        if (section == null) {
            section = create(API + "/courses/" + course + "/sections", "{\"name\":\"Unit\",\"sort_order\":1}");
        }
        return create(API + "/sections/" + section + "/nodes", nodeJson);
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    /** Headers injected by the Gateway. */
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
