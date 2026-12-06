package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.models.NodeType;
import java.util.Optional;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodeUnlockRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.PrerequisiteService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-13, CA4: una regla que cambia rige para todos los alumnos, salvo para quien ya superó el
 * nodo o cerró un intento en él. Cubre agregar un prerrequisito, pasar de OR a AND, que quien no
 * había llegado siga las reglas nuevas, quien ya superó el propio nodo, un nodo que gana un
 * prerrequisito, que cambiar la regla no escribe desbloqueos y que un cambio rechazado no registra nada.
 */
@SpringBootTest
class NodeUnlockRetroactivityTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private PrerequisiteService prerequisiteService;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private NodeUnlockRepository nodeUnlocks;

    private MockMvc mvc;

    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Catálogo del Motor, simulado: todo desafío es del profesor y está publicado. */
    @MockitoBean
    private MotorCatalogClient motorCatalog;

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
    }

    @Test
    void aStudentWhoUnlockedLosesItWhenAPrerequisiteIsAdded() throws Exception {
        String p = newNode();
        String q = newNode();
        String x = newNode();
        setRules(x, "AND", p);
        UUID ana = enroll();
        UUID bob = enroll();
        complete(ana, p);
        assertTrue(satisfied(x, ana));

        setRules(x, "AND", p, q);

        assertFalse(satisfied(x, ana));
        assertFalse(satisfied(x, bob));
        complete(bob, p);
        assertFalse(satisfied(x, bob));
    }

    @Test
    void switchingFromOrToAndAppliesToEveryone() throws Exception {
        String p = newNode();
        String q = newNode();
        String x = newNode();
        setRules(x, "OR", p, q);
        UUID ana = enroll();
        UUID carla = enroll();
        complete(ana, p);
        assertTrue(satisfied(x, ana));

        setRules(x, "AND", p, q);

        assertFalse(satisfied(x, ana));
        complete(carla, p);
        assertFalse(satisfied(x, carla));
    }

    @Test
    void aStudentWhoHadNotReachedTheNodeFollowsTheNewRules() throws Exception {
        String p = newNode();
        String q = newNode();
        String x = newNode();
        setRules(x, "AND", p, q);
        UUID bob = enroll();
        complete(bob, p);
        assertFalse(satisfied(x, bob));

        setRules(x, "OR", p, q);

        assertTrue(satisfied(x, bob));
    }

    @Test
    void aStudentWhoAlreadyCompletedTheNodeKeepsIt() throws Exception {
        String p = newNode();
        String q = newNode();
        String x = newNode();
        setRules(x, "AND", p);
        UUID ana = enroll();
        complete(ana, x);

        setRules(x, "AND", p, q);

        assertTrue(satisfied(x, ana));
    }

    @Test
    void aNodeThatGainsAPrerequisiteBlocksWhoNeverTriedIt() throws Exception {
        String p = newNode();
        String x = newNode();
        UUID ana = enroll();
        assertTrue(satisfied(x, ana));

        setRules(x, "AND", p);
        UUID dave = enroll();

        assertFalse(satisfied(x, ana));
        assertFalse(satisfied(x, dave));
    }

    @Test
    void changingTheRulesWritesNoUnlockRecords() throws Exception {
        String p = newNode();
        String q = newNode();
        String x = newNode();
        setRules(x, "AND", p);
        UUID ana = enroll();
        complete(ana, p);

        setRules(x, "AND", p, q);
        setRules(x, "OR", p, q);
        setRules(x, "AND", p);

        assertTrue(unlockedStudents(UUID.fromString(x)).isEmpty());
    }

    @Test
    void aRejectedChangeRegistersNothing() throws Exception {
        String a = newNode();
        String b = newNode();
        setRules(a, "AND", b);
        UUID ana = enroll();
        complete(ana, b);

        mvc.perform(rules(b, "AND", a)).andExpect(status().isConflict());

        assertTrue(unlockedStudents(UUID.fromString(a)).isEmpty());
        assertTrue(unlockedStudents(UUID.fromString(b)).isEmpty());
    }

    private boolean satisfied(String nodeId, UUID studentId) {
        return prerequisiteService.isSatisfied(UUID.fromString(nodeId), studentId);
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

    private void complete(UUID studentId, String nodeId) {
        completedNodes.save(CompletedNodeEntity.builder()
                .studentId(studentId).nodeId(UUID.fromString(nodeId)).build());
    }

    private void setRules(String nodeId, String mode, String... prerequisiteIds) throws Exception {
        mvc.perform(rules(nodeId, mode, prerequisiteIds)).andExpect(status().isOk());
    }

    private MockHttpServletRequestBuilder rules(String nodeId, String mode, String... prerequisiteIds) {
        String ids = prerequisiteIds.length == 0 ? "" : "\"" + String.join("\",\"", prerequisiteIds) + "\"";
        return patch(API + "/nodes/" + nodeId + "/rules")
                .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"mode\":\"" + mode + "\",\"prerequisite_node_ids\":[" + ids + "]}");
    }

    private String newNode() throws Exception {
        if (section == null) {
            section = create(API + "/courses/" + course + "/sections", "{\"name\":\"Unit\",\"sort_order\":1}");
        }
        return create(API + "/sections/" + section + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID() + "\",\"sort_order\":1,\"challenge_id\":\""
                        + UUID.randomUUID() + "\",\"lives_policy\":\"STANDARD\",\"mandatory\":true}");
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

    private List<UUID> unlockedStudents(UUID nodeId) {
        return nodeUnlocks.findAll().stream()
                .filter(unlock -> nodeId.equals(unlock.getNodeId()))
                .map(unlock -> unlock.getStudentId())
                .toList();
    }
}
