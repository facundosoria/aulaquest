package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.ProgressScope;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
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
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-59.5: el avance del alumno trae, en cada nodo bloqueado por una regla, lo que le falta
 * ({@code missing} para la regla del nodo, {@code unit_missing} para la de su unidad). Lo arma el
 * mismo evaluador que decide el gate, así que cada caso compara también con {@code block_reason}.
 */
@SpringBootTest
class ProgressMissingTest {

    private static final String API = "/api/roadmap";

    private static final String PENDING = "prerequisite_pending";

    private static final String UNIT_PENDING = "unit_prerequisite_pending";

    private static final String MISSING = "missing";

    private static final String UNIT_MISSING = "unit_missing";

    private static final String NODES = "nodes";

    private static final String SECTIONS = "sections";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private XpMovementRepository movements;

    @MockitoBean
    private CohortOwnershipClient ownership;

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
        livesAre(3);
    }

    @Test
    @DisplayName("A y (B o C): sin nada superado le faltan A y el grupo B o C")
    void aStudentWithNothingMissesAAndTheGroup() throws Exception {
        String[] nodes = nestedRule();
        UUID student = enroll(0);

        Map<String, Object> view = nodeOf(student, nodes[3]);

        assertEquals(PENDING, view.get("block_reason"));
        assertEquals(gap("AND", 0, List.of(nodes[0]), List.of(gap("OR", 0, List.of(nodes[1], nodes[2])))),
                view.get(MISSING));
        assertFalse(view.containsKey(UNIT_MISSING));
    }

    @Test
    @DisplayName("A y (B o C): con solo A le falta «B o C»")
    void aStudentWithOnlyAMissesBOrC() throws Exception {
        String[] nodes = nestedRule();
        UUID student = enroll(0, nodes[0]);

        assertEquals(gap("AND", 0, List.of(), List.of(gap("OR", 0, List.of(nodes[1], nodes[2])))),
                nodeOf(student, nodes[3]).get(MISSING));
    }

    @Test
    @DisplayName("A y (B o C): con B y C pero sin A solo le falta A")
    void aStudentWithBAndCMissesOnlyA() throws Exception {
        String[] nodes = nestedRule();
        UUID student = enroll(0, nodes[1], nodes[2]);

        assertEquals(gap("AND", 0, List.of(nodes[0])), nodeOf(student, nodes[3]).get(MISSING));
    }

    @Test
    @DisplayName("A y (B o C): con A y B, o con A y C, el nodo se habilita y no trae faltante")
    void aStudentWhoMeetsTheRuleHasNothingMissing() throws Exception {
        String[] nodes = nestedRule();

        for (String second : new String[] {nodes[1], nodes[2]}) {
            Map<String, Object> view = nodeOf(enroll(0, nodes[0], second), nodes[3]);

            assertEquals("enabled", view.get("status"));
            assertNull(view.get("block_reason"));
            assertFalse(view.containsKey(MISSING));
            assertFalse(view.containsKey(UNIT_MISSING));
        }
    }

    @Test
    @DisplayName("XP mínimo: con 499 le falta 1, con 500 y con 501 no le falta nada")
    void theMissingXpIsExactAtTheEdge() throws Exception {
        String a = newNode();
        String target = newNode();
        patchRule(NODES, target, andXp(500, leaf(a)));

        assertEquals(gap("AND", 1, List.of()), nodeOf(enroll(499, a), target).get(MISSING));
        assertFalse(nodeOf(enroll(500, a), target).containsKey(MISSING));
        assertFalse(nodeOf(enroll(501, a), target).containsKey(MISSING));
        assertEquals(gap("AND", 400, List.of(a)), nodeOf(enroll(100), target).get(MISSING));
    }

    @Test
    @DisplayName("una regla que solo pide XP dice cuántos XP faltan y ningún elemento")
    void anXpOnlyRuleMissesJustXp() throws Exception {
        String target = newNode();
        patchRule(NODES, target, andXp(500));

        assertEquals(gap("AND", 500, List.of()), nodeOf(enroll(0), target).get(MISSING));
    }

    @Test
    @DisplayName("el XP de un grupo anidado se informa en ese grupo")
    void aNestedGroupReportsItsOwnXp() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();
        patchRule(NODES, target, "{\"op\":\"AND\",\"operands\":[" + leaf(a)
                + ",{\"op\":\"OR\",\"min_xp\":100,\"operands\":[" + leaf(b) + "]}]}");

        assertEquals(gap("AND", 0, List.of(), List.of(gap("OR", 60, List.of(b)))),
                nodeOf(enroll(40, a), target).get(MISSING));
    }

    @Test
    @DisplayName("regla plana en modo O: le falta cualquiera de las aristas, con operador OR")
    void aFlatOrRuleReportsTheEdgesWithOr() throws Exception {
        String b = newNode();
        String c = newNode();
        String target = newNode();
        patchFlat(NODES, target, "OR", "prerequisite_node_ids", b, c);

        assertEquals(gap("OR", 0, List.of(b, c)), nodeOf(enroll(0), target).get(MISSING));
        assertEquals("enabled", nodeOf(enroll(0, c), target).get("status"));
    }

    @Test
    @DisplayName("regla plana en modo Y: solo faltan las aristas que no superó")
    void aFlatAndRuleReportsTheUnpassedEdges() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();
        patchFlat(NODES, target, "AND", "prerequisite_node_ids", a, b);

        assertEquals(gap("AND", 0, List.of(b)), nodeOf(enroll(0, a), target).get(MISSING));
    }

    @Test
    @DisplayName("regla de unidad: el nodo trae unit_missing con la unidad que falta y no trae missing")
    void aUnitRuleIsReportedApartFromTheNodeRule() throws Exception {
        String first = newSection();
        newNodeIn(first, true);
        String second = newSection();
        String target = newNodeIn(second, true);
        patchFlat(SECTIONS, second, "AND", "prerequisite_section_ids", first);

        Map<String, Object> view = nodeOf(enroll(0), target);

        assertEquals(UNIT_PENDING, view.get("block_reason"));
        assertEquals(gap("AND", 0, List.of(first)), view.get(UNIT_MISSING));
        assertFalse(view.containsKey(MISSING));
    }

    @Test
    @DisplayName("regla de unidad con XP: faltan la unidad y los XP del mínimo")
    void aUnitRuleWithXpReportsTheUnitAndTheXp() throws Exception {
        String first = newSection();
        String done = newNodeIn(first, true);
        String second = newSection();
        String target = newNodeIn(second, true);
        patchRule(SECTIONS, second, andXp(300, leaf(first)));

        assertEquals(gap("AND", 300, List.of(first)), nodeOf(enroll(0), target).get(UNIT_MISSING));
        assertEquals(gap("AND", 100, List.of()), nodeOf(enroll(200, done), target).get(UNIT_MISSING));
    }

    @Test
    @DisplayName("una hoja dada de baja no figura como faltante")
    void aRemovedLeafIsNotReportedAsMissing() throws Exception {
        String[] nodes = nestedRule();
        mvc.perform(delete(API + "/nodes/" + nodes[1]).with(professorActing())).andExpect(status().isNoContent());

        assertEquals(gap("AND", 0, List.of(), List.of(gap("OR", 0, List.of(nodes[2])))),
                nodeOf(enroll(0, nodes[0]), nodes[3]).get(MISSING));
        assertEquals("enabled", nodeOf(enroll(0, nodes[0], nodes[2]), nodes[3]).get("status"));
    }

    @Test
    @DisplayName("si se dan de baja todas las hojas de un grupo, el grupo desaparece del faltante")
    void aGroupWithoutLiveLeavesDisappears() throws Exception {
        String[] nodes = nestedRule();
        mvc.perform(delete(API + "/nodes/" + nodes[1]).with(professorActing())).andExpect(status().isNoContent());
        mvc.perform(delete(API + "/nodes/" + nodes[2]).with(professorActing())).andExpect(status().isNoContent());

        assertEquals(gap("AND", 0, List.of(nodes[0])), nodeOf(enroll(0), nodes[3]).get(MISSING));
    }

    @Test
    @DisplayName("una unidad dada de baja no figura en unit_missing")
    void aRemovedUnitIsNotReportedAsMissing() throws Exception {
        String first = newSection();
        newNodeIn(first, true);
        String removed = newSection();
        newNodeIn(removed, true);
        String second = newSection();
        String target = newNodeIn(second, true);
        patchFlat(SECTIONS, second, "AND", "prerequisite_section_ids", first, removed);
        mvc.perform(delete(API + "/sections/" + removed).with(professorActing())).andExpect(status().isNoContent());

        assertEquals(gap("AND", 0, List.of(first)), nodeOf(enroll(0), target).get(UNIT_MISSING));
    }

    @Test
    @DisplayName("un nodo sin reglas y uno completado no traen faltante")
    void freeAndCompletedNodesCarryNoMissing() throws Exception {
        String free = newNode();
        String a = newNode();
        String target = newNode();
        patchFlat(NODES, target, "AND", "prerequisite_node_ids", a);
        UUID student = enroll(0, a, target);

        assertEquals("enabled", nodeOf(student, free).get("status"));
        assertFalse(nodeOf(student, free).containsKey(MISSING));
        assertEquals("completed", nodeOf(student, target).get("status"));
        assertFalse(nodeOf(student, target).containsKey(MISSING));
    }

    @Test
    @DisplayName("al endurecer la regla, quien la cumplía deja de cumplirla y ve lo que le falta")
    void aTighterRuleShowsWhatIsMissingToWhoReachedItBefore() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();
        patchFlat(NODES, target, "AND", "prerequisite_node_ids", a);
        UUID reached = enroll(0, a);
        patchFlat(NODES, target, "AND", "prerequisite_node_ids", a, b);

        Map<String, Object> view = nodeOf(reached, target);

        assertEquals("locked", view.get("status"));
        assertEquals(gap("AND", 0, List.of(b)), view.get(MISSING));
        assertEquals(gap("AND", 0, List.of(b)), nodeOf(enroll(0, a), target).get(MISSING));
    }

    @Test
    @DisplayName("otros motivos de bloqueo no traen faltante: sin vidas y curso archivado")
    void otherBlockReasonsCarryNoMissing() throws Exception {
        String target = newNode();
        livesAre(0);

        Map<String, Object> noLives = nodeOf(enroll(0), target);

        assertEquals("no_lives", noLives.get("block_reason"));
        assertFalse(noLives.containsKey(MISSING));
        assertFalse(noLives.containsKey(UNIT_MISSING));

        RoadmapEntity roadmap = roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow();
        roadmap.setArchived(true);
        roadmaps.save(roadmap);
        Map<String, Object> archived = nodeOf(enroll(0), target);

        assertEquals("course_archived", archived.get("block_reason"));
        assertFalse(archived.containsKey(MISSING));
    }

    @Test
    @DisplayName("roadmap por curso: los XP que faltan salen del total del curso")
    void aCourseScopedRoadmapCountsTheCourseXp() throws Exception {
        String target = newNode();
        patchRule(NODES, target, andXp(500));
        UUID student = enroll(300);
        addOwnRoadmapXp(student, 150);

        assertEquals(gap("AND", 200, List.of()), nodeOf(student, target).get(MISSING));
    }

    @Test
    @DisplayName("roadmap por roadmap: los XP que faltan salen del roadmap y no del total del curso")
    void aRoadmapScopedRoadmapCountsItsOwnXp() throws Exception {
        String target = newNode();
        patchRule(NODES, target, andXp(500));
        RoadmapEntity roadmap = roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow();
        roadmap.setProgressScope(ProgressScope.ROADMAP);
        roadmaps.saveAndFlush(roadmap);
        UUID student = enroll(9000);
        addOwnRoadmapXp(student, 150);

        assertEquals(gap("AND", 350, List.of()), nodeOf(student, target).get(MISSING));
    }

    @Test
    @DisplayName("el gate responde igual: el mismo motivo y sin faltante en su respuesta")
    void theGateKeepsItsAnswerAndItsVocabulary() throws Exception {
        String[] nodes = nestedRule();
        UUID student = enroll(0, nodes[0]);

        String body = mvc.perform(get(API + "/courses/" + course + "/students/" + student
                        + "/nodes/" + nodes[3] + "/eligibility")
                        .header("X-Principal-Type", "service").header("X-Organization-Id", com.utn.tpi.roadmap.support.TestOrganization.ID.toString())
                        .header("X-Service-Id", "challenge-service")
                        .header("X-Service-Scopes", "roadmap.gate.read"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertEquals(false, JsonPath.read(body, "$.data.eligible"));
        assertEquals(PENDING, JsonPath.read(body, "$.data.reason"));
        assertFalse(body.contains(MISSING));
        assertEquals(PENDING, nodeOf(student, nodes[3]).get("block_reason"));
    }

    // ---------------------------------------------------------------- ayudas

    /** Crea A, B, C y X con la regla {@code A y (B o C)}; devuelve [A, B, C, X]. */
    private String[] nestedRule() throws Exception {
        String a = newNode();
        String b = newNode();
        String c = newNode();
        String target = newNode();
        patchRule(NODES, target, "{\"op\":\"AND\",\"operands\":[" + leaf(a)
                + ",{\"op\":\"OR\",\"operands\":[" + leaf(b) + "," + leaf(c) + "]}]}");
        return new String[] {a, b, c, target};
    }

    private static Map<String, Object> gap(String op, int missingXp, List<String> elements) {
        return gap(op, missingXp, elements, List.of());
    }

    private static Map<String, Object> gap(String op, int missingXp, List<String> elements,
                                           List<Map<String, Object>> groups) {
        return Map.of("op", op, "missing_xp", missingXp, "missing_elements", elements, "missing_groups", groups);
    }

    private static String leaf(String elementId) {
        return "{\"element_id\":\"" + elementId + "\"}";
    }

    private static String andXp(long minXp, String... leaves) {
        return "{\"op\":\"AND\",\"min_xp\":" + minXp + ",\"operands\":[" + String.join(",", leaves) + "]}";
    }

    private Map<String, Object> nodeOf(UUID student, String nodeId) throws Exception {
        String body = mvc.perform(get(API + "/courses/" + course + "/students/" + student + "/progress")
                        .with(request -> {
                            request.addHeader("X-Principal-Type", "user");
                            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
                            request.addHeader("X-User-Id", student.toString());
                            request.addHeader("X-User-Roles", Roles.STUDENT);
                            return request;
                        }))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<Map<String, Object>> found = JsonPath.read(body, "$.data.nodes[?(@.node_id=='" + nodeId + "')]");
        assertEquals(1, found.size(), "el nodo debe aparecer una sola vez");
        return found.getFirst();
    }

    private void livesAre(int active) {
        lenient().when(inventory.fetchLives(any(), any())).thenAnswer(call ->
                new StudentLives(call.getArgument(0), call.getArgument(1), active, 0));
    }

    private UUID enroll(long xp, String... done) {
        UUID studentId = UUID.randomUUID();
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(studentId);
        state.setActive(true);
        state.setTotalXp(xp);
        studentCourses.save(state);
        for (String nodeId : done) {
            completedNodes.save(CompletedNodeEntity.builder()
                    .studentId(studentId).nodeId(UUID.fromString(nodeId)).build());
        }
        return studentId;
    }

    private void addOwnRoadmapXp(UUID studentId, long xp) {
        UUID roadmapId = roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow().getId();
        movements.save(XpMovementEntity.builder().eventId(UUID.randomUUID()).courseCohortId(course)
                .studentId(studentId).challengeId(UUID.randomUUID()).roadmapId(roadmapId)
                .countedInCourse(false).xp(xp).build());
    }

    private void patchRule(String owners, String ownerId, String ruleJson) throws Exception {
        patchBody(owners, ownerId, "{\"rule\":" + ruleJson + "}");
    }

    private void patchFlat(String owners, String ownerId, String mode, String field, String... ids) throws Exception {
        patchBody(owners, ownerId, "{\"mode\":\"" + mode + "\",\"" + field + "\":[\""
                + String.join("\",\"", ids) + "\"]}");
    }

    private void patchBody(String owners, String ownerId, String body) throws Exception {
        mvc.perform(patch(API + "/" + owners + "/" + ownerId + "/rules").with(professorActing())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
    }

    private String newNode() throws Exception {
        if (section == null) {
            section = newSection();
        }
        return newNodeIn(section, true);
    }

    private String newSection() throws Exception {
        return create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Unit-" + UUID.randomUUID() + "\",\"sort_order\":1}");
    }

    private String newNodeIn(String sectionId, boolean mandatory) throws Exception {
        return create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID()
                        + "\",\"sort_order\":1,\"challenge_id\":\"" + UUID.randomUUID()
                        + "\",\"lives_policy\":\"STANDARD\",\"mandatory\":" + mandatory + "}");
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(professorActing())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private RequestPostProcessor professorActing() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professor.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }
}
