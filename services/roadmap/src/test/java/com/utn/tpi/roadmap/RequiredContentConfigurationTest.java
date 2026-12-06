package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.models.NodeType;
import java.util.Optional;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-11, T-11.1: {@code PATCH /nodes/{id}/mandatory}, los escenarios BDD (Dado/Cuando/Entonces)
 * de punta a punta con la API y el gate de HU-15.
 * <ul>
 *   <li>Marking content as mandatory changes unit completion, without adding node prerequisites.</li>
 *   <li>Adding mandatory content preserves completed nodes and independent node access.</li>
 *   <li>Escenario 3 (CA3): quien no puede editar el grafo se rechaza por permiso, ya sea por
 *       rol o por no ser el profesor dueño de la cohorte ({@link CohortOwnershipClient},
 *       T-01.4, igual que el resto del editor).</li>
 *   <li>Escenario 4 (CA4): dar de baja el nodo hace que deje de contar sin borrar las lecturas
 *       ya registradas.</li>
 * </ul>
 * También cubre las validaciones propias del endpoint: solo nodos CONTENIDO, nodo inexistente
 * y curso archivado.
 */
@SpringBootTest
class RequiredContentConfigurationTest {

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
    void scenario1MarkingAsMandatoryDoesNotAddNodePrerequisites() throws Exception {
        // Dado un nodo de contenido que no es obligatorio y un desafío en la misma unidad
        String content = newContentNode();
        String challenge = newChallengeNode();
        UUID student = enroll();
        assertNull(reasonFor(challenge, student));

        // Cuando el profesor lo marca como obligatorio
        mandatory(content, true).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.node_id").value(content))
                .andExpect(jsonPath("$.data.mandatory").value(true));

        // Entonces solo cuenta para completar la unidad; el gate no añade un prerrequisito de nodo
        assertNull(reasonFor(challenge, student));
    }

    @Test
    void scenario2CompletedNodesAndIndependentPendingNodesKeepTheirStatus()
            throws Exception {
        // Dado un alumno que ya superó un desafío de la unidad, con la regla anterior
        String oldMandatory = newContentNode();
        mandatory(oldMandatory, true).andExpect(status().isOk());
        String completedChallenge = newChallengeNode();
        String pendingChallenge = newChallengeNode();
        UUID student = enroll();
        read(oldMandatory, student).andExpect(status().isOk());
        assertNull(reasonFor(completedChallenge, student));
        completedNodes.save(CompletedNodeEntity.builder()
                .studentId(student).nodeId(UUID.fromString(completedChallenge)).build());

        // Cuando el profesor agrega un contenido obligatorio nuevo, sin leer
        String newMandatory = newContentNode();
        mandatory(newMandatory, true).andExpect(status().isOk());

        // Entonces lo ya superado sigue registrado (no se revierte, RF-CFG-06)...
        assertTrue(completedNodes.existsByStudentIdAndNodeId(student, UUID.fromString(completedChallenge)));
        // Pending challenges remain available when they have no explicit prerequisites.
        assertNull(reasonFor(pendingChallenge, student));
    }

    @Test
    void scenario3SomeoneWhoCannotEditTheGraphIsRejectedForPermission() throws Exception {
        // Dado un nodo de contenido
        String content = newContentNode();

        // Cuando un estudiante intenta cambiar la obligatoriedad
        mvc.perform(mandatoryAs(Roles.STUDENT, content, true))

                // Entonces se rechaza por permiso
                .andExpect(status().isForbidden());
    }

    @Test
    void scenario3bStrangerProfessorIsForbiddenWithoutChanges() throws Exception {
        // Dado un nodo de contenido y un profesor que no es dueño de la cohorte
        String content = newContentNode();
        lenient().when(ownership.isOwner(professor, course)).thenReturn(false);

        // Cuando intenta cambiar la obligatoriedad
        mandatory(content, true)

                // Entonces se rechaza por permiso, sin efectos
                .andExpect(status().isForbidden());
        assertEquals(false, nodes.findById(UUID.fromString(content)).orElseThrow().isMandatory());
    }

    @Test
    void scenario4DeletingTheNodeStopsCountingWithoutDeletingTheReadings() throws Exception {
        // Dado un nodo obligatorio con lecturas registradas
        String content = newContentNode();
        mandatory(content, true).andExpect(status().isOk());
        String challenge = newChallengeNode();
        UUID student = enroll();
        read(content, student).andExpect(status().isOk());
        assertNull(reasonFor(challenge, student));

        // Cuando el profesor lo da de baja
        mvc.perform(delete(API + "/nodes/" + content).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isNoContent());

        // Entonces deja de contar: el gate ya no lo exige a un alumno nuevo que no lo leyó
        UUID other = enroll();
        assertNull(reasonFor(challenge, other));
        // ...y su lectura sigue registrada: no se borra
        assertTrue(contentReadings.findByStudentIdAndNodeId(student, UUID.fromString(content)).isPresent());
    }

    @Test
    void rejectsANodeThatIsNotContent() throws Exception {
        String challenge = newChallengeNode();

        mandatory(challenge, true)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("no es un contenido")));
    }

    @Test
    void rejectsANodeThatDoesNotExist() throws Exception {
        mandatory(UUID.randomUUID().toString(), true).andExpect(status().isNotFound());
    }

    @Test
    void rejectsWhenTheCourseIsArchived() throws Exception {
        String content = newContentNode();
        RoadmapEntity roadmap = roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow();
        roadmap.setArchived(true);
        roadmaps.save(roadmap);

        mandatory(content, true).andExpect(status().isConflict());
    }

    @Test
    void canChangeTheFlagBackAndForth() throws Exception {
        String content = newContentNode();

        mandatory(content, true).andExpect(status().isOk()).andExpect(jsonPath("$.data.mandatory").value(true));
        mandatory(content, false).andExpect(status().isOk()).andExpect(jsonPath("$.data.mandatory").value(false));
        mandatory(content, true).andExpect(status().isOk()).andExpect(jsonPath("$.data.mandatory").value(true));
    }

    private GateReason reasonFor(String nodeId, UUID studentId) {
        return gate.evaluate(course, UUID.fromString(nodeId), studentId).reason();
    }

    @Test
    void readingContentSatisfiesAnExplicitPrerequisite() throws Exception {
        String content = newContentNode();
        mandatory(content, true).andExpect(status().isOk());
        String challenge = newChallengeNode();
        mvc.perform(patch(API + "/nodes/" + challenge + "/rules")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"AND\",\"prerequisite_node_ids\":[\"" + content + "\"]}"))
                .andExpect(status().isOk());
        UUID student = enroll();

        assertEquals(GateReason.PREREQUISITE_PENDING, reasonFor(challenge, student));
        read(content, student).andExpect(status().isOk());
        assertNull(reasonFor(challenge, student));
        assertEquals(1, studentCourses.findByCourseCohortIdAndStudentId(course, student)
                .orElseThrow().getMaxStreak());
    }

    @Test
    void changingRulesAppliesToWhoReadBefore() throws Exception {
        String content = newContentNode();
        mandatory(content, true).andExpect(status().isOk());
        String challenge = newChallengeNode();
        mvc.perform(patch(API + "/nodes/" + challenge + "/rules")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"AND\",\"prerequisite_node_ids\":[\"" + content + "\"]}"))
                .andExpect(status().isOk());
        UUID student = enroll();
        read(content, student).andExpect(status().isOk());
        String newContent = newContentNode();
        mandatory(newContent, true).andExpect(status().isOk());
        mvc.perform(patch(API + "/nodes/" + challenge + "/rules")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"AND\",\"prerequisite_node_ids\":[\"" + newContent + "\"]}"))
                .andExpect(status().isOk());

        assertEquals(GateReason.PREREQUISITE_PENDING, reasonFor(challenge, student));
        assertEquals(GateReason.PREREQUISITE_PENDING, reasonFor(challenge, enroll()));
    }

    private ResultActions mandatory(String nodeId, boolean value) throws Exception {
        return mvc.perform(mandatoryAs(Roles.COURSE_PROFESSOR, nodeId, value));
    }

    private MockHttpServletRequestBuilder mandatoryAs(String role, String nodeId, boolean value) {
        return patch(API + "/nodes/" + nodeId + "/mandatory").with(actingAs(role, professor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"mandatory\":" + value + "}");
    }

    private ResultActions read(String nodeId, UUID studentId) throws Exception {
        return mvc.perform(post(API + "/nodes/" + nodeId + "/read").with(actingAs(Roles.STUDENT, studentId)));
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
                + "\",\"sort_order\":1,\"resource_url\":\"https://example.com/guia\","
                + "\"resource_type\":\"pdf\"}");
    }

    private String newChallengeNode() throws Exception {
        return create("{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"Challenge-" + UUID.randomUUID()
                + "\",\"sort_order\":2,\"challenge_id\":\"" + UUID.randomUUID() + "\"}");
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
