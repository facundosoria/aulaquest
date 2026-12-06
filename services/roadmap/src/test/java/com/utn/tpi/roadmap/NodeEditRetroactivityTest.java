package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.models.NodeType;
import java.util.Optional;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-41.5: editar un nodo no revierte desbloqueos ni completados. Cubre renombrar por PUT,
 * cambiar la política de vidas por PATCH, marcar no disponible, cambiar obligatoriedad,
 * reemplazar reglas y reordenar: el completado y el desbloqueo ya alcanzados siguen registrados.
 */
@SpringBootTest
class NodeEditRetroactivityTest {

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
    void renamingViaPutKeepsCompletionAndUnlock() throws Exception {
        UUID challenge = UUID.randomUUID();
        String p = newNode(challenge);
        String x = newNode(challenge);
        UUID ana = enroll();
        complete(ana, p);
        setRules(x, "AND", p);
        assertTrue(satisfied(x, ana));
        complete(ana, x);

        mvc.perform(put(API + "/nodes/" + x)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"renamed-" + UUID.randomUUID()
                                + "\",\"sort_order\":1,\"challenge_id\":\"" + challenge
                                + "\",\"mandatory\":false,\"lives_policy\":\"STANDARD\"}"))
                .andExpect(status().isOk());

        assertTrue(completedNodes.existsByStudentIdAndNodeId(ana, UUID.fromString(x)));
        assertTrue(satisfied(x, ana));
    }

    @Test
    void patchingLivesPolicyKeepsCompletion() throws Exception {
        UUID challenge = UUID.randomUUID();
        String x = newNode(challenge);
        UUID ana = enroll();
        complete(ana, x);

        mvc.perform(patch(API + "/nodes/" + x)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lives_policy\":\"RECOVERY\"}"))
                .andExpect(status().isOk());

        assertTrue(completedNodes.existsByStudentIdAndNodeId(ana, UUID.fromString(x)));
    }

    @Test
    void markingUnavailableKeepsRecords() throws Exception {
        UUID challenge = UUID.randomUUID();
        String p = newNode(challenge);
        String x = newNode(challenge);
        UUID ana = enroll();
        complete(ana, p);
        setRules(x, "AND", p);
        assertTrue(satisfied(x, ana));
        complete(ana, x);

        mvc.perform(patch(API + "/nodes/" + x + "/availability")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"available\":false}"))
                .andExpect(status().isOk());

        assertTrue(completedNodes.existsByStudentIdAndNodeId(ana, UUID.fromString(x)));
        assertTrue(satisfied(x, ana));
    }

    @Test
    void togglingMandatoryViaPutKeepsCompletion() throws Exception {
        UUID challenge = UUID.randomUUID();
        String x = newNode(challenge);
        UUID ana = enroll();
        complete(ana, x);

        mvc.perform(put(API + "/nodes/" + x)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID()
                                + "\",\"sort_order\":1,\"challenge_id\":\"" + challenge
                                + "\",\"mandatory\":true,\"lives_policy\":\"STANDARD\"}"))
                .andExpect(status().isOk());

        assertTrue(completedNodes.existsByStudentIdAndNodeId(ana, UUID.fromString(x)));
    }

    @Test
    void replacingRulesKeepsExistingUnlock() throws Exception {
        UUID challenge = UUID.randomUUID();
        String p = newNode(challenge);
        String x = newNode(challenge);
        setRules(x, "AND", p);
        UUID ana = enroll();
        complete(ana, p);
        assertTrue(satisfied(x, ana));

        setRules(x, "AND");

        assertTrue(satisfied(x, ana));
    }

    @Test
    void reorderingKeepsUnlock() throws Exception {
        UUID challenge = UUID.randomUUID();
        String p = newNode(challenge);
        String x = newNode(challenge);
        UUID ana = enroll();
        complete(ana, p);
        setRules(x, "AND", p);
        assertTrue(satisfied(x, ana));

        mvc.perform(patch(API + "/nodes/" + x)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sort_order\":2}"))
                .andExpect(status().isOk());

        assertTrue(satisfied(x, ana));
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

    private String newNode(UUID challenge) throws Exception {
        if (section == null) {
            section = create(API + "/courses/" + course + "/sections", "{\"name\":\"Unit\",\"sort_order\":1}");
        }
        return create(API + "/sections/" + section + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID() + "\",\"sort_order\":1,\"challenge_id\":\""
                        + challenge + "\",\"lives_policy\":\"STANDARD\",\"mandatory\":true}");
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
