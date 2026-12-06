package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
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
import com.utn.tpi.roadmap.rules.RuleElementType;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleLeaf;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import com.utn.tpi.roadmap.services.PrerequisiteService;
import com.utn.tpi.roadmap.services.SectionPrerequisiteService;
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

import static com.utn.tpi.roadmap.rules.RuleGroup.and;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-58 y HT-20, T-58.1 y T-20.2: el XP mínimo de las reglas de nodo y de unidad se guarda, se lee
 * y lo evalúa el gate con el XP del alumno en el ámbito de su roadmap (por curso o por roadmap).
 * También cubre el congelado de desbloqueos ya alcanzados (HU-13, CA4) cuando el XP se endurece.
 */
@SpringBootTest
class MinXpRulesTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private RuleTreeStore store;

    @Autowired
    private PrerequisiteService nodeGate;

    @Autowired
    private SectionPrerequisiteService sectionGate;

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

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private String section;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        RoadmapTestSupport.allowTestOrganization(ownership);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED",
                        NodeType.PRACTICAL_CHALLENGE, professor)));
    }

    // ---------------------------------------------------------------- guardar y leer

    @Test
    @DisplayName("la regla de un nodo con XP mínimo se guarda, se devuelve y se lee en el roadmap")
    void aNodeRuleWithMinXpIsSavedAndRead() throws Exception {
        String a = newNode();
        String target = newNode();

        mvc.perform(rule("nodes", target, andXp(500, leafJson(a))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rule.min_xp").value(500))
                .andExpect(jsonPath("$.data.rule.operands[0].element_id").value(a));

        mvc.perform(get(API + "/courses/" + course).with(actingAs()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[0].nodes[?(@.id=='" + target + "')].rule.min_xp").value(500));
        assertEquals(Optional.of(and(new RuleLeaf(id(a), RuleElementType.NODE)).withMinXp(500L)),
                store.find(id(target), RuleOwnerType.NODE));
    }

    @Test
    @DisplayName("la regla de una unidad con XP mínimo se guarda, se devuelve y se lee en el roadmap")
    void aSectionRuleWithMinXpIsSavedAndRead() throws Exception {
        String s2 = newSection();
        String s4 = newSection();

        mvc.perform(rule("sections", s4, andXp(500, leafJson(s2))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rule.min_xp").value(500))
                .andExpect(jsonPath("$.data.rule.operands[0].element_id").value(s2));

        mvc.perform(get(API + "/courses/" + course).with(actingAs()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[?(@.id=='" + s4 + "')].rule.min_xp").value(500));
    }

    @Test
    @DisplayName("un XP mínimo de 0 se guarda y no bloquea a nadie")
    void aZeroMinXpIsSavedAndDoesNotBlock() throws Exception {
        String a = newNode();
        String target = newNode();
        mvc.perform(rule("nodes", target, andXp(0, leafJson(a)))).andExpect(status().isOk());
        UUID student = enroll(0);
        complete(student, a);

        assertTrue(nodeGate.isSatisfied(id(target), student));
    }

    @Test
    @DisplayName("un XP mínimo negativo se rechaza con 400 y no guarda nada, en nodos y en unidades")
    void aNegativeMinXpIsRejected() throws Exception {
        String a = newNode();
        String target = newNode();
        String s1 = newSection();
        String s2 = newSection();

        mvc.perform(rule("nodes", target, andXp(-1, leafJson(a)))).andExpect(status().isBadRequest());
        mvc.perform(rule("sections", s2, andXp(-10, leafJson(s1)))).andExpect(status().isBadRequest());

        assertEquals(Optional.empty(), store.find(id(target), RuleOwnerType.NODE));
        assertEquals(Optional.empty(), store.find(id(s2), RuleOwnerType.SECTION));
    }

    @Test
    @DisplayName("una regla que solo exige XP, sin operandos, se guarda como árbol")
    void anXpOnlyRuleIsSavedAsATree() throws Exception {
        String target = newNode();

        mvc.perform(rule("nodes", target, andXp(300)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rule.min_xp").value(300))
                .andExpect(jsonPath("$.data.prerequisite_node_ids.length()").value(0));

        assertEquals(Optional.of(and().withMinXp(300L)), store.find(id(target), RuleOwnerType.NODE));
    }

    @Test
    @DisplayName("el XP mínimo de un grupo hijo se guarda y se devuelve")
    void aNestedMinXpIsSavedAndRead() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();
        String child = "{\"op\":\"OR\",\"min_xp\":50,\"operands\":[" + leafJson(b) + "]}";

        mvc.perform(rule("nodes", target, "{\"op\":\"AND\",\"operands\":[" + leafJson(a) + "," + child + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rule.operands[1].min_xp").value(50));
    }

    @Test
    @DisplayName("el pedido plano de siempre sigue sin XP mínimo y borra el árbol con XP")
    void aFlatRequestDropsTheXp() throws Exception {
        String a = newNode();
        String target = newNode();
        mvc.perform(rule("nodes", target, andXp(500, leafJson(a)))).andExpect(status().isOk());

        mvc.perform(patch(API + "/nodes/" + target + "/rules").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"AND\",\"prerequisite_node_ids\":[\"" + a + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rule.min_xp").doesNotExist());

        assertEquals(Optional.empty(), store.find(id(target), RuleOwnerType.NODE));
    }

    // ---------------------------------------------------------------- el gate evalúa el XP

    @Test
    @DisplayName("nodo: con 499 XP sigue bloqueado, con 500 y con 501 se desbloquea")
    void theNodeGateHonoursTheMinXpAtTheEdge() throws Exception {
        String a = newNode();
        String target = newNode();
        mvc.perform(rule("nodes", target, andXp(500, leafJson(a)))).andExpect(status().isOk());

        assertFalse(nodeGate.isSatisfied(id(target), enrollDone(499, a)));
        assertTrue(nodeGate.isSatisfied(id(target), enrollDone(500, a)));
        assertTrue(nodeGate.isSatisfied(id(target), enrollDone(501, a)));
    }

    @Test
    @DisplayName("nodo: el XP solo no alcanza si falta un prerrequisito")
    void enoughXpDoesNotReplaceAMissingPrerequisite() throws Exception {
        String a = newNode();
        String target = newNode();
        mvc.perform(rule("nodes", target, andXp(500, leafJson(a)))).andExpect(status().isOk());

        assertFalse(nodeGate.isSatisfied(id(target), enrollDone(9000)));
    }

    @Test
    @DisplayName("nodo: una regla solo con XP se cumple al llegar al mínimo")
    void anXpOnlyNodeRuleIsMetAtTheMinimum() throws Exception {
        String target = newNode();
        mvc.perform(rule("nodes", target, andXp(500))).andExpect(status().isOk());

        assertFalse(nodeGate.isSatisfied(id(target), enroll(499)));
        assertTrue(nodeGate.isSatisfied(id(target), enroll(500)));
    }

    @Test
    @DisplayName("nodo: con XP dentro de un grupo OR anidado, la rama sin XP no lo exige")
    void aNestedXpOnlyAppliesToItsOwnGroup() throws Exception {
        String a = newNode();
        String b = newNode();
        String target = newNode();
        String branch = "{\"op\":\"AND\",\"min_xp\":300,\"operands\":[" + leafJson(b) + "]}";
        mvc.perform(rule("nodes", target, "{\"op\":\"OR\",\"operands\":[" + leafJson(a) + "," + branch + "]}"))
                .andExpect(status().isOk());

        assertTrue(nodeGate.isSatisfied(id(target), enrollDone(0, a)));
        assertFalse(nodeGate.isSatisfied(id(target), enrollDone(299, b)));
        assertTrue(nodeGate.isSatisfied(id(target), enrollDone(300, b)));
    }

    @Test
    @DisplayName("nodo: una hoja dada de baja se poda y el XP del grupo se sigue exigiendo")
    void aDeletedLeafIsPrunedButTheXpIsStillRequired() throws Exception {
        String a = newNode();
        String target = newNode();
        mvc.perform(rule("nodes", target, andXp(500, leafJson(a)))).andExpect(status().isOk());
        mvc.perform(delete(API + "/nodes/" + a).with(actingAs())).andExpect(status().isNoContent());

        assertFalse(nodeGate.isSatisfied(id(target), enroll(499)));
        assertTrue(nodeGate.isSatisfied(id(target), enroll(500)));
    }

    @Test
    @DisplayName("sección 4 con la 2 y 500 XP: con 300 XP sigue bloqueada, con 500 se abre")
    void theSectionGateHonoursTheMinXp() throws Exception {
        String s2 = newSection();
        String s4 = newSection();
        String n2 = mandatoryNodeIn(s2);
        mvc.perform(rule("sections", s4, andXp(500, leafJson(s2)))).andExpect(status().isOk());
        UUID short300 = enroll(300);
        UUID enough = enroll(500);
        complete(short300, n2);
        complete(enough, n2);

        assertFalse(sectionGate.isSatisfied(id(s4), short300));
        assertTrue(sectionGate.isSatisfied(id(s4), enough));
    }

    @Test
    @DisplayName("sección: la unidad requisito sigue haciendo falta aunque sobre el XP")
    void enoughXpDoesNotReplaceAnIncompleteSection() throws Exception {
        String s2 = newSection();
        String s4 = newSection();
        mandatoryNodeIn(s2);
        mvc.perform(rule("sections", s4, andXp(500, leafJson(s2)))).andExpect(status().isOk());

        assertFalse(sectionGate.isSatisfied(id(s4), enroll(5000)));
    }

    @Test
    @DisplayName("sección: una unidad requisito dada de baja se ignora y queda solo el XP")
    void aDeletedRequiredSectionLeavesOnlyTheXp() throws Exception {
        String s2 = newSection();
        String s4 = newSection();
        mandatoryNodeIn(s2);
        mvc.perform(rule("sections", s4, andXp(500, leafJson(s2)))).andExpect(status().isOk());
        mvc.perform(delete(API + "/sections/" + s2).with(actingAs())).andExpect(status().isNoContent());

        assertFalse(sectionGate.isSatisfied(id(s4), enroll(499)));
        assertTrue(sectionGate.isSatisfied(id(s4), enroll(500)));
    }

    @Test
    @DisplayName("agregar XP a la unidad 4 no saca a quien ya completó un nodo de ella")
    void addingXpToASectionKeepsWhoAlreadyWorksInIt() throws Exception {
        String s2 = newSection();
        String s4 = newSection();
        String n4 = mandatoryNodeIn(s4);
        UUID working = enroll(300);
        UUID outsider = enroll(300);
        UUID elsewhere = enroll(300);
        complete(working, n4);
        complete(elsewhere, mandatoryNodeIn(s2));

        mvc.perform(rule("sections", s4, andXp(500, leafJson(s2)))).andExpect(status().isOk());

        assertTrue(sectionGate.isSatisfied(id(s4), working));
        assertFalse(sectionGate.isSatisfied(id(s4), outsider));
        assertFalse(sectionGate.isSatisfied(id(s4), elsewhere));
    }

    @Test
    @DisplayName("el XP que sube desbloquea al mismo alumno sin tocar la regla")
    void risingXpUnlocksTheSameStudent() throws Exception {
        String target = newNode();
        mvc.perform(rule("nodes", target, andXp(500))).andExpect(status().isOk());
        UUID student = enroll(300);
        assertFalse(nodeGate.isSatisfied(id(target), student));

        setTotalXp(student, 500);

        assertTrue(nodeGate.isSatisfied(id(target), student));
    }

    // ---------------------------------------------------------------- ámbito: curso o roadmap

    @Test
    @DisplayName("roadmap por curso: la regla mide el total del curso e ignora el XP propio de otro modo")
    void aCourseScopedRoadmapMeasuresTheCourseTotal() throws Exception {
        String target = newNode();
        mvc.perform(rule("nodes", target, andXp(500))).andExpect(status().isOk());
        UUID student = enroll(500);
        addOwnRoadmapXp(student, 100);

        assertTrue(nodeGate.isSatisfied(id(target), student));
    }

    @Test
    @DisplayName("roadmap por roadmap: la regla mide el XP del roadmap y no el total del curso")
    void aRoadmapScopedRoadmapMeasuresItsOwnXp() throws Exception {
        String target = newNode();
        mvc.perform(rule("nodes", target, andXp(500))).andExpect(status().isOk());
        setScope(ProgressScope.ROADMAP);
        UUID richInTheCourse = enroll(9000);
        UUID richInTheRoadmap = enroll(0);
        addOwnRoadmapXp(richInTheRoadmap, 499);
        UUID atTheEdge = enroll(0);
        addOwnRoadmapXp(atTheEdge, 500);

        assertFalse(nodeGate.isSatisfied(id(target), richInTheCourse));
        assertFalse(nodeGate.isSatisfied(id(target), richInTheRoadmap));
        assertTrue(nodeGate.isSatisfied(id(target), atTheEdge));
    }

    @Test
    @DisplayName("roadmap por roadmap: la regla de una unidad también mide el XP del roadmap")
    void aRoadmapScopedSectionRuleMeasuresItsOwnXp() throws Exception {
        String s4 = newSection();
        mvc.perform(rule("sections", s4, andXp(500))).andExpect(status().isOk());
        setScope(ProgressScope.ROADMAP);
        UUID richInTheCourse = enroll(9000);
        UUID enough = enroll(0);
        addOwnRoadmapXp(enough, 500);

        assertFalse(sectionGate.isSatisfied(id(s4), richInTheCourse));
        assertTrue(sectionGate.isSatisfied(id(s4), enough));
    }

    // ---------------------------------------------------------------- desbloqueos ya alcanzados (HU-13 CA4)

    @Test
    @DisplayName("al endurecer el XP la regla rige para todos: quien llegaba con la regla vieja ya no cumple")
    void aTighterXpAppliesToEveryone() throws Exception {
        String a = newNode();
        String target = newNode();
        mvc.perform(rule("nodes", target, andXp(100, leafJson(a)))).andExpect(status().isOk());
        UUID reached = enrollDone(150, a);
        UUID notYet = enrollDone(50, a);
        assertTrue(nodeGate.isSatisfied(id(target), reached));
        assertFalse(nodeGate.isSatisfied(id(target), notYet));

        mvc.perform(rule("nodes", target, andXp(1000, leafJson(a)))).andExpect(status().isOk());

        assertFalse(nodeGate.isSatisfied(id(target), reached));
        assertFalse(nodeGate.isSatisfied(id(target), notYet));
    }

    @Test
    @DisplayName("en un roadmap por roadmap el XP mínimo se mide con el XP propio, no con el total del curso")
    void minXpUsesTheRoadmapXp() throws Exception {
        String a = newNode();
        String target = newNode();
        setScope(ProgressScope.ROADMAP);
        mvc.perform(rule("nodes", target, andXp(100, leafJson(a)))).andExpect(status().isOk());
        UUID rich = enrollDone(9000, a);
        UUID inTheRoadmap = enrollDone(0, a);
        addOwnRoadmapXp(inTheRoadmap, 100);

        assertFalse(nodeGate.isSatisfied(id(target), rich));
        assertTrue(nodeGate.isSatisfied(id(target), inTheRoadmap));
    }

    @Test
    @DisplayName("agregar un XP mínimo a un nodo libre bloquea a quien no lo tiene, también a los ya inscriptos")
    void addingXpToAFreeNodeBlocksWhoLacksIt() throws Exception {
        String target = newNode();
        UUID enrolled = enroll(0);

        mvc.perform(rule("nodes", target, andXp(500))).andExpect(status().isOk());
        UUID enrolledLater = enroll(0);

        assertFalse(nodeGate.isSatisfied(id(target), enrolled));
        assertFalse(nodeGate.isSatisfied(id(target), enrolledLater));
    }

    // ---------------------------------------------------------------- ayudas

    private static String leafJson(String elementId) {
        return "{\"element_id\":\"" + elementId + "\"}";
    }

    private static String andXp(long minXp, String... leaves) {
        return "{\"op\":\"AND\",\"min_xp\":" + minXp + ",\"operands\":[" + String.join(",", leaves) + "]}";
    }

    private static UUID id(String value) {
        return UUID.fromString(value);
    }

    private MockHttpServletRequestBuilder rule(String owners, String ownerId, String ruleJson) {
        return patch(API + "/" + owners + "/" + ownerId + "/rules").with(actingAs())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"rule\":" + ruleJson + "}");
    }

    private UUID enroll(long xp) {
        UUID studentId = UUID.randomUUID();
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(studentId);
        state.setActive(true);
        state.setTotalXp(xp);
        studentCourses.save(state);
        return studentId;
    }

    private UUID enrollDone(long xp, String... done) {
        UUID studentId = enroll(xp);
        for (String nodeId : done) {
            complete(studentId, nodeId);
        }
        return studentId;
    }

    private void setTotalXp(UUID studentId, long xp) {
        StudentCourseEntity state = studentCourses.findByCourseCohortIdAndStudentId(course, studentId).orElseThrow();
        state.setTotalXp(xp);
        studentCourses.save(state);
    }

    private void complete(UUID studentId, String nodeId) {
        completedNodes.save(CompletedNodeEntity.builder().studentId(studentId).nodeId(id(nodeId)).build());
    }

    /** Pasa el roadmap del nodo a otro modo de XP, directo en la entidad. */
    private void setScope(ProgressScope scope) {
        RoadmapEntity roadmap = primaryRoadmap();
        roadmap.setProgressScope(scope);
        roadmaps.saveAndFlush(roadmap);
    }

    /** Suma XP propio del roadmap del nodo: un movimiento que no sumó al curso. */
    private void addOwnRoadmapXp(UUID studentId, long xp) {
        movements.save(XpMovementEntity.builder().eventId(UUID.randomUUID()).courseCohortId(course)
                .studentId(studentId).challengeId(UUID.randomUUID()).roadmapId(primaryRoadmap().getId())
                .countedInCourse(false).xp(xp).build());
    }

    private RoadmapEntity primaryRoadmap() {
        return roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow();
    }

    private String newNode() throws Exception {
        if (section == null) {
            section = newSection();
        }
        return createNode(section, true);
    }

    private String newSection() throws Exception {
        return create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Unit-" + UUID.randomUUID() + "\",\"sort_order\":1}");
    }

    private String mandatoryNodeIn(String sectionId) throws Exception {
        return createNode(sectionId, true);
    }

    private String createNode(String sectionId, boolean mandatory) throws Exception {
        return create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID()
                        + "\",\"sort_order\":1,\"challenge_id\":\"" + UUID.randomUUID()
                        + "\",\"lives_policy\":\"STANDARD\",\"mandatory\":" + mandatory + "}");
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private RequestPostProcessor actingAs() {
        return RoadmapTestSupport.actingAs(Roles.COURSE_PROFESSOR, professor);
    }
}
