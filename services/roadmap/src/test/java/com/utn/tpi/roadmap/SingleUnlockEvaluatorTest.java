package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CoursesMaterialClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.NodeDetailDto;
import com.utn.tpi.roadmap.dtos.ProgressDtos.NodeProgressView;
import com.utn.tpi.roadmap.models.NodeStatus;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.GateEvaluator;
import com.utn.tpi.roadmap.services.NodeDetailService;
import com.utn.tpi.roadmap.services.NodeProgressService;
import com.utn.tpi.roadmap.services.ProgressService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import com.utn.tpi.roadmap.services.UnitMaterialService;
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
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-20.1: el desbloqueo de un nodo lo decide un solo evaluador. Con reglas
 * anidadas {@code A y (B o C)}, el gate, el progreso, el detalle del nodo, el
 * material de la unidad y la marca de lectura responden lo mismo al mismo alumno, también
 * cuando la regla exige XP mínimo (T-20.2).
 */
@SpringBootTest
class SingleUnlockEvaluatorTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private GateEvaluator evaluator;

    @Autowired
    private NodeProgressService progress;

    @Autowired
    private NodeDetailService detail;

    @Autowired
    private UnitMaterialService materials;

    @Autowired
    private ProgressService progressService;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private NodeRepository nodes;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    @MockitoBean
    private InventoryClient inventory;

    @MockitoBean
    private CoursesMaterialClient coursesMaterial;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private RoadmapRef ref;

    private String section;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED",
                        NodeType.PRACTICAL_CHALLENGE, professor)));
        lenient().when(inventory.fetchLives(any(), any())).thenAnswer(call ->
                new StudentLives(call.getArgument(0), call.getArgument(1), 3, 0));
        lenient().when(coursesMaterial.materialOf(any(), any())).thenReturn(List.of());
    }

    @Test
    @DisplayName("A y (B o C): los cinco lugares coinciden para cada alumno")
    void nestedRuleGivesTheSameAnswerEverywhere() throws Exception {
        String a = practical();
        String b = practical();
        String c = practical();
        String target = content();
        rule(target, "{\"op\":\"AND\",\"operands\":[" + leaf(a) + ",{\"op\":\"OR\",\"operands\":["
                + leaf(b) + "," + leaf(c) + "]}]}");

        assertAgree(false, enroll());
        assertAgree(false, enrollDoing(a));
        assertAgree(true, enrollDoing(a, b));
        assertAgree(true, enrollDoing(a, c));
        assertAgree(false, enrollDoing(b, c));
        assertAgree(true, enrollDoing(a, b, c));
    }

    @Test
    @DisplayName("una hoja dada de baja no bloquea: los cinco lugares lo ven igual")
    void removedLeafDoesNotBlockAnywhere() throws Exception {
        String a = practical();
        String b = practical();
        String c = practical();
        String target = content();
        rule(target, "{\"op\":\"AND\",\"operands\":[" + leaf(a) + ",{\"op\":\"OR\",\"operands\":["
                + leaf(b) + "," + leaf(c) + "]}]}");
        mvc.perform(delete(API + "/nodes/" + b).with(actingAs())).andExpect(status().isNoContent());

        assertAgree(true, enrollDoing(a, c));
        assertAgree(false, enrollDoing(c));
    }

    @Test
    @DisplayName("un nodo sin reglas está desbloqueado en los cinco lugares")
    void nodeWithoutRulesIsOpenEverywhere() throws Exception {
        content();

        assertAgree(true, enroll());
    }

    @Test
    @DisplayName("A con 500 XP: 499 bloquea, 500 y 501 desbloquean, igual en los cinco lugares")
    void minXpEdgeGivesTheSameAnswerEverywhere() throws Exception {
        String a = practical();
        String target = content();
        rule(target, withXp(500, leaf(a)));

        assertAgree(false, enrollWithXp(499, a));
        assertAgree(true, enrollWithXp(500, a));
        assertAgree(true, enrollWithXp(501, a));
        assertAgree(false, enrollWithXp(900));
    }

    @Test
    @DisplayName("una regla que solo pide XP se cumple recién al llegar al mínimo, en los cinco lugares")
    void xpOnlyRuleGivesTheSameAnswerEverywhere() throws Exception {
        String target = content();
        rule(target, withXp(500));

        assertAgree(false, enrollWithXp(0));
        assertAgree(false, enrollWithXp(499));
        assertAgree(true, enrollWithXp(500));
    }

    @Test
    @DisplayName("el XP de un grupo anidado solo se exige si ese grupo hace falta")
    void nestedGroupXpGivesTheSameAnswerEverywhere() throws Exception {
        String a = practical();
        String b = practical();
        String c = practical();
        String target = content();
        String alternatives = "{\"op\":\"OR\",\"min_xp\":100,\"operands\":[" + leaf(b) + "," + leaf(c) + "]}";
        rule(target, "{\"op\":\"AND\",\"operands\":[" + leaf(a) + "," + alternatives + "]}");

        assertAgree(false, enrollWithXp(99, a, b));
        assertAgree(true, enrollWithXp(100, a, c));
        assertAgree(false, enrollWithXp(500, a));
    }

    @Test
    @DisplayName("el mismo alumno se desbloquea cuando su XP sube hasta el mínimo")
    void unlocksWhenTheStudentsXpRises() throws Exception {
        String a = practical();
        String target = content();
        rule(target, withXp(500, leaf(a)));
        UUID student = enrollWithXp(300, a);
        assertAgree(false, student);

        addXp(student, 200);

        assertAgree(true, student);
    }

    @Test
    @DisplayName("un alumno que no llega al XP queda con el motivo de prerrequisito pendiente")
    void shortOfXpIsBlockedByThePendingPrerequisite() throws Exception {
        String a = practical();
        String target = content();
        rule(target, withXp(500, leaf(a)));
        UUID student = enrollWithXp(499, a);

        NodeEntity node = nodes.findById(UUID.fromString(target)).orElseThrow();

        assertEquals(Optional.of(GateReason.PREREQUISITE_PENDING), evaluator.unlockBlock(node, student));
    }

    private static String withXp(long minXp, String... leaves) {
        return "{\"op\":\"AND\",\"min_xp\":" + minXp + ",\"operands\":[" + String.join(",", leaves) + "]}";
    }

    private UUID enrollWithXp(long xp, String... done) {
        UUID studentId = enrollDoing(done);
        addXp(studentId, xp);
        return studentId;
    }

    private void addXp(UUID studentId, long xp) {
        StudentCourseEntity state = studentCourses.findByCourseCohortIdAndStudentId(course, studentId).orElseThrow();
        state.setTotalXp(state.getTotalXp() + xp);
        studentCourses.save(state);
    }

    private void assertAgree(boolean unlocked, UUID student) {
        assertAgree(unlocked, student, lastContent);
    }

    private void assertAgree(boolean unlocked, UUID student, String target) {
        UUID nodeId = UUID.fromString(target);
        assertEquals(unlocked, nodes.findById(nodeId).map(n -> evaluator.unlockBlock(n, student).isEmpty())
                .orElseThrow(), "evaluador");
        assertEquals(unlocked, gateOf(nodeId, student), "gate de lectura");
        assertEquals(unlocked, progressOf(nodeId, student) != NodeStatus.LOCKED, "progreso");
        assertEquals(unlocked, !NodeDetailDto.LOCKED.equals(detail.detail(ref, nodeId, student).status()),
                "detalle del nodo");
        assertEquals(unlocked, !isLockedMaterial(nodeId, student), "material de la unidad");
        assertEquals(unlocked, canMarkAsRead(nodeId, student), "marcar como leído");
    }

    private boolean gateOf(UUID nodeId, UUID student) {
        return nodes.findById(nodeId).map(n -> evaluator.evaluateForReading(n, student,
                new GateEvaluator.Context(false, true, () -> new StudentLives(course, student, 3, 0))).eligible())
                .orElseThrow();
    }

    private NodeStatus progressOf(UUID nodeId, UUID student) {
        return progress.progressFor(ref, student).nodes().stream()
                .filter(view -> view.nodeId().equals(nodeId))
                .map(NodeProgressView::status)
                .findFirst().orElseThrow();
    }

    private boolean isLockedMaterial(UUID nodeId, UUID student) {
        return materials.materialsOf(ref, student).units().stream()
                .flatMap(unit -> unit.materials().stream())
                .filter(material -> material.nodeId().equals(nodeId))
                .anyMatch(material -> "LOCKED".equals(material.status()));
    }

    private boolean canMarkAsRead(UUID nodeId, UUID student) {
        try {
            progressService.markAsRead(nodeId, student);
            return true;
        } catch (ApiException e) {
            return false;
        }
    }

    private String lastContent;

    private String content() throws Exception {
        String id = create(API + "/sections/" + sectionId() + "/nodes",
                "{\"type\":\"CONTENT\",\"name\":\"c-" + UUID.randomUUID() + "\",\"sort_order\":9,"
                        + "\"mandatory\":true,\"resource_url\":\"https://example.com/guia\","
                        + "\"resource_type\":\"pdf\"}");
        nodes.findById(UUID.fromString(id)).ifPresent(node -> {
            node.setContentId(UUID.randomUUID());
            nodes.save(node);
        });
        ref = RoadmapRef.primaryOf(course, nodes.findById(UUID.fromString(id)).orElseThrow()
                .getSection().getRoadmap().getId());
        lastContent = id;
        return id;
    }

    private String practical() throws Exception {
        return create(API + "/sections/" + sectionId() + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID()
                        + "\",\"sort_order\":1,\"challenge_id\":\"" + UUID.randomUUID()
                        + "\",\"lives_policy\":\"STANDARD\",\"mandatory\":true}");
    }

    private String sectionId() throws Exception {
        if (section == null) {
            section = create(API + "/courses/" + course + "/sections",
                    "{\"name\":\"Unit-" + UUID.randomUUID() + "\",\"sort_order\":1}");
        }
        return section;
    }

    private void rule(String nodeId, String ruleJson) throws Exception {
        mvc.perform(patch(API + "/nodes/" + nodeId + "/rules").with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"rule\":" + ruleJson + "}"))
                .andExpect(status().isOk());
    }

    private static String leaf(String elementId) {
        return "{\"element_id\":\"" + elementId + "\"}";
    }

    private UUID enroll() {
        UUID studentId = UUID.randomUUID();
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(studentId);
        state.setActive(true);
        studentCourses.save(state);
        return studentId;
    }

    private UUID enrollDoing(String... done) {
        UUID studentId = enroll();
        for (String nodeId : done) {
            completedNodes.save(CompletedNodeEntity.builder()
                    .studentId(studentId).nodeId(UUID.fromString(nodeId)).build());
        }
        return studentId;
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs())
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private RequestPostProcessor actingAs() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professor.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }
}
