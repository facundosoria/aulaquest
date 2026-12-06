package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.models.NodeType;
import java.util.Optional;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.ContentReadingEntity;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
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

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Progreso general del alumno ({@code GET .../students/{id}/progress}): XP,
 * vidas vigentes y el estado de cada nodo. Los criterios de bloqueo copian
 * los de la acción real, no el gate: para CONTENIDO, solo el prerrequisito
 * propio (igual que {@code markAsRead}); para el resto, además la lectura
 * obligatoria de la sección y las vidas (igual que {@code GateService}).
 * Inventario se fija con 3 vidas: el stub en memoria las deriva de los UUID
 * al azar y con 0 vidas el desafío quedaría bloqueado por otro motivo.
 */
@SpringBootTest
class StudentProgressTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private ContentReadingRepository contentReadings;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    @MockitoBean
    private InventoryClient inventory;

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
        lenient().when(inventory.fetchLives(any(), any()))
                .thenAnswer(invocation -> new StudentLives(invocation.getArgument(0), invocation.getArgument(1), 3, 0));
    }

    @Test
    void contentNodeIsEnabledThenCompletedAfterReading() throws Exception {
        String content = createContentNode(false);
        enroll();

        mvc.perform(progress(student)).andExpect(status().isOk())
                .andExpect(jsonPath(statusOf(content)).value("enabled"));

        mvc.perform(post(API + "/nodes/" + content + "/read").with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk());

        mvc.perform(progress(student)).andExpect(status().isOk())
                .andExpect(jsonPath(statusOf(content)).value("completed"));
    }

    @Test
    void contentNodeWithPendingChallengePrerequisiteIsLocked() throws Exception {
        // Un prerrequisito de contenido nunca se satisface (no genera completed_node,
        // ver PrerequisiteService): usamos un desafío, el único caso que sí se supera.
        String gate = createChallengeNode(true);
        String content = createContentNode(false);
        addPrerequisite(content, gate);
        enroll();

        mvc.perform(progress(student)).andExpect(status().isOk())
                .andExpect(jsonPath(statusOf(content)).value("locked"));

        completedNodes.save(CompletedNodeEntity.builder().studentId(student).nodeId(UUID.fromString(gate)).build());

        mvc.perform(progress(student)).andExpect(status().isOk())
                .andExpect(jsonPath(statusOf(content)).value("enabled"));
    }

    @Test
    void challengeNodeIsAvailableWhileMandatoryContentOnlyAffectsUnitCompletion() throws Exception {
        String mandatory = createContentNode(true);
        String challenge = createChallengeNode();
        enroll();

        mvc.perform(progress(student)).andExpect(status().isOk())
                .andExpect(jsonPath(statusOf(challenge)).value("enabled"));

        mvc.perform(post(API + "/nodes/" + mandatory + "/read").with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk());

        mvc.perform(progress(student)).andExpect(status().isOk())
                .andExpect(jsonPath(statusOf(challenge)).value("enabled"));
    }

    @Test
    void challengeNodeIsCompletedWhenAlreadyPassed() throws Exception {
        String challenge = createChallengeNode();
        enroll();
        completedNodes.save(
                CompletedNodeEntity.builder().studentId(student).nodeId(UUID.fromString(challenge)).build());

        mvc.perform(progress(student)).andExpect(status().isOk())
                .andExpect(jsonPath(statusOf(challenge)).value("completed"));
    }

    @Test
    void xpAndLivesComeThrough() throws Exception {
        createContentNode(false);
        StudentCourseEntity state = enroll();
        state.setTotalXp(750);
        studentCourses.save(state);

        mvc.perform(progress(student)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.student_id").value(student.toString()))
                .andExpect(jsonPath("$.data.course_id").value(course.toString()))
                .andExpect(jsonPath("$.data.xp_total").value(750))
                .andExpect(jsonPath("$.data.current_lives").value(3))
                .andExpect(jsonPath("$.data.recovery_pending").value(false));
    }

    @Test
    void recoveryPendingComesThroughFromThePersistedValue() throws Exception {
        createContentNode(false);
        StudentCourseEntity state = enroll();
        state.setRecoveryPending(true);
        studentCourses.save(state);

        mvc.perform(progress(student)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recovery_pending").value(true));
    }

    @Test
    void recoveryPendingDoesNotDecideTheGate() throws Exception {
        String challenge = createChallengeNode();
        StudentCourseEntity state = enroll();
        state.setRecoveryPending(true);
        studentCourses.save(state);

        // Inventario responde con vidas libres (stub del setUp): la marca local
        // es informativa y no debe bloquear el nodo.
        mvc.perform(progress(student)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recovery_pending").value(true))
                .andExpect(jsonPath(statusOf(challenge)).value("enabled"));
    }

    @Test
    void rejectsWhenTheStudentIsNotEnrolled() throws Exception {
        createContentNode(false);

        mvc.perform(progress(student)).andExpect(status().isForbidden());
    }

    @Test
    void rejectsWhenTheCourseHasNoRoadmap() throws Exception {
        // Matriculado: sin matrícula el filtro por comisión responde 403 antes de buscar el roadmap.
        StudentCourseEntity state = enroll();
        UUID withoutRoadmap = UUID.randomUUID();
        state.setCourseCohortId(withoutRoadmap);
        studentCourses.save(state);

        mvc.perform(get(API + "/courses/" + withoutRoadmap + "/students/" + student + "/progress")
                        .with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isNotFound());
    }

    @Test
    void progressIgnoresCompletionsAndReadingsFromOtherCoursesOrRoadmaps() throws Exception {
        String content = createContentNode(false);
        enroll();

        // Crea nodos en otro curso para que existan en la tabla node y cumplan el FK
        UUID otherCourse = UUID.randomUUID();
        String otherSection = create(API + "/courses/" + otherCourse + "/sections", "{\"name\":\"OtherUnit\",\"sort_order\":1}");
        String otherChallenge = create(API + "/sections/" + otherSection + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"OtherChallenge\",\"sort_order\":1,\"challenge_id\":\"" + UUID.randomUUID() + "\"}");
        String otherContent = create(API + "/sections/" + otherSection + "/nodes",
                "{\"type\":\"CONTENT\",\"name\":\"OtherReading\",\"sort_order\":2,\"mandatory\":false,"
                        + "\"resource_url\":\"https://example.com/guia\",\"resource_type\":\"pdf\"}");

        // Guarda completado y lectura del otro curso para este alumno
        completedNodes.save(CompletedNodeEntity.builder().studentId(student).nodeId(UUID.fromString(otherChallenge)).build());
        contentReadings.save(ContentReadingEntity.builder().studentId(student).nodeId(UUID.fromString(otherContent)).build());

        // El progreso de este curso solo debe contener el nodo del curso y estar habilitado
        mvc.perform(progress(student)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nodes.length()").value(3))
                .andExpect(jsonPath("$.data.nodes[?(@.node_id == '" + content + "')].node_id").value(content))
                .andExpect(jsonPath("$.data.nodes[?(@.node_id == '" + content + "')].status").value("enabled"));
    }

    @Test
    void studentCanReadOwnProgressButNotAnothers() throws Exception {
        createContentNode(false);
        enroll();
        UUID other = UUID.randomUUID();

        mvc.perform(progress(student)).andExpect(status().isOk());
        mvc.perform(get(API + "/courses/" + course + "/students/" + student + "/progress")
                        .with(actingAs(Roles.STUDENT, other)))
                .andExpect(status().isForbidden());
    }

    @Test
    void professorAndAdminCanReadAnyStudentsProgress() throws Exception {
        createContentNode(false);
        enroll();

        mvc.perform(get(API + "/courses/" + course + "/students/" + student + "/progress")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk());
        mvc.perform(get(API + "/courses/" + course + "/students/" + student + "/progress")
                        .with(actingAs(Roles.ADMIN, professor)))
                .andExpect(status().isOk());
    }

    private static String statusOf(String nodeId) {
        return "$.data.nodes[?(@.node_id=='" + nodeId + "')].status";
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder progress(UUID studentId) {
        return get(API + "/courses/" + course + "/students/" + studentId + "/progress")
                .with(actingAs(Roles.STUDENT, studentId));
    }

    private StudentCourseEntity enroll() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(true);
        state.setLives(3);
        return studentCourses.save(state);
    }

    private void addPrerequisite(String nodeId, String prerequisiteNodeId) throws Exception {
        mvc.perform(post(API + "/nodes/" + nodeId + "/prerequisites").with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"prerequisite_node_id\":\"" + prerequisiteNodeId + "\"}"))
                .andExpect(status().isCreated());
    }

    private String createContentNode(boolean mandatory) throws Exception {
        return create("{\"type\":\"CONTENT\",\"name\":\"Reading-" + UUID.randomUUID()
                + "\",\"sort_order\":1,\"mandatory\":" + mandatory
                + ",\"resource_url\":\"https://example.com/guia\",\"resource_type\":\"pdf\"}");
    }

    private String createChallengeNode() throws Exception {
        return createChallengeNode(false);
    }

    private String createChallengeNode(boolean mandatory) throws Exception {
        return create("{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"Challenge-" + UUID.randomUUID()
                + "\",\"sort_order\":2,\"mandatory\":" + mandatory
                + ",\"challenge_id\":\"" + UUID.randomUUID() + "\"}");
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
