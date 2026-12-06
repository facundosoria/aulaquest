package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.clients.courses.CourseAiPolicyClient;
import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.models.NodeType;
import java.util.Optional;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.ContentReadingEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-41.4 (CA6, HU-41): el log de edición de un nodo lleva autor, fecha,
 * campos cambiados y alumnos afectados, y se consulta por nodo.
 */
@SpringBootTest
class NodeEditLogTest {

    @Autowired
    private NodeRepository nodes;

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private ContentReadingRepository readings;

    @Autowired
    private XpMovementRepository movements;

    private MockMvc mvc;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private CourseAiPolicyClient courseAiPolicy;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private String section;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(courseAiPolicy.isAiEnabled(any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED",
                        NodeType.PRACTICAL_CHALLENGE, professor)));
    }

    @Test
    void putRenameRecordsAuthorDateAndChangedFields() throws Exception {
        UUID challenge = UUID.randomUUID();
        String node = newNode(challenge);

        mvc.perform(put(API + "/nodes/" + node)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"renamed-" + UUID.randomUUID()
                                + "\",\"sort_order\":1,\"challenge_id\":\"" + challenge
                                + "\",\"mandatory\":false,\"lives_policy\":\"STANDARD\"}"))
                .andExpect(status().isOk());

        mvc.perform(get(API + "/nodes/" + node + "/edit-log")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].edited_by").value(professor.toString()))
                .andExpect(jsonPath("$.data[0].edited_at").exists())
                .andExpect(jsonPath("$.data[0].changed_fields").value(hasItem("name")))
                .andExpect(jsonPath("$.data[0].affected_students").value(0));
    }

    @Test
    void patchWithProgressCountsTheAffectedStudent() throws Exception {
        UUID challenge = UUID.randomUUID();
        String node = newNode(challenge);
        UUID ana = enroll();
        complete(ana, node);
        enroll();

        mvc.perform(patch(API + "/nodes/" + node)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lives_policy\":\"RECOVERY\"}"))
                .andExpect(status().isOk());

        mvc.perform(get(API + "/nodes/" + node + "/edit-log")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].changed_fields").value(hasItem("livesPolicy")))
                .andExpect(jsonPath("$.data[0].affected_students").value(1));
    }

    /** Leer un contenido solo deja una fila en content_reading: igual cuenta como progreso. */
    @Test
    void patchOnAContentNodeCountsWhoReadIt() throws Exception {
        String node = newContentNode();
        UUID reader = enroll();
        readings.save(ContentReadingEntity.builder().studentId(reader).nodeId(UUID.fromString(node)).build());
        enroll();

        mvc.perform(patch(API + "/nodes/" + node)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"renamed-" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isOk());

        mvc.perform(get(API + "/nodes/" + node + "/edit-log")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].affected_students").value(1));
    }

    /** Un intento cerrado, aunque no haya superado el nodo, también cuenta. */
    @Test
    void patchCountsWhoClosedAnAttemptWithoutPassing() throws Exception {
        UUID challenge = UUID.randomUUID();
        String node = newNode(challenge);
        UUID student = enroll();
        movements.save(XpMovementEntity.builder().eventId(UUID.randomUUID()).courseCohortId(course)
                .studentId(student).challengeId(challenge).nodeId(UUID.fromString(node)).xp(0).build());

        mvc.perform(patch(API + "/nodes/" + node)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lives_policy\":\"RECOVERY\"}"))
                .andExpect(status().isOk());

        mvc.perform(get(API + "/nodes/" + node + "/edit-log")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].affected_students").value(1));
    }

    @Test
    void putRecordsTheWindowAndTheChallengeParameters() throws Exception {
        UUID challenge = UUID.randomUUID();
        String node = newNode(challenge);

        mvc.perform(put(API + "/nodes/" + node)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"configured-" + UUID.randomUUID()
                                + "\",\"sort_order\":1,\"challenge_id\":\"" + challenge
                                + "\",\"mandatory\":false,\"lives_policy\":\"STANDARD\""
                                + ",\"available_from\":\"2026-01-10T10:00:00Z\""
                                + ",\"available_until\":\"2026-02-10T10:00:00Z\""
                                + ",\"allowed_retries\":2,\"time_limit_minutes\":45}"))
                .andExpect(status().isOk());

        mvc.perform(get(API + "/nodes/" + node + "/edit-log")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].changed_fields").value(hasItem("availableFrom")))
                .andExpect(jsonPath("$.data[0].changed_fields").value(hasItem("availableUntil")))
                .andExpect(jsonPath("$.data[0].changed_fields").value(hasItem("allowedRetries")))
                .andExpect(jsonPath("$.data[0].changed_fields").value(hasItem("timeLimitMinutes")));
    }

    @Test
    void putRecordsTheAiAssistants() throws Exception {
        UUID challenge = UUID.randomUUID();
        String name = "ia-" + UUID.randomUUID();
        String node = newNode(challenge, name, ",\"ai_roles\":[\"TUTOR\"]");

        mvc.perform(put(API + "/nodes/" + node)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"" + name
                                + "\",\"sort_order\":1,\"challenge_id\":\"" + challenge
                                + "\",\"mandatory\":true,\"lives_policy\":\"STANDARD\""
                                + ",\"ai_roles\":[\"CORRECTOR\"]}"))
                .andExpect(status().isOk());

        mvc.perform(get(API + "/nodes/" + node + "/edit-log")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].changed_fields").value(hasItem("aiRoles")));

        // Volver a heredar también es una decisión del profesor y queda auditada.
        mvc.perform(put(API + "/nodes/" + node)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"" + name
                                + "\",\"sort_order\":1,\"challenge_id\":\"" + challenge
                                + "\",\"mandatory\":true,\"lives_policy\":\"STANDARD\""
                                + ",\"ai_roles\":null}"))
                .andExpect(status().isOk());

        mvc.perform(get(API + "/nodes/" + node + "/edit-log")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].changed_fields").value(hasItem("aiRoles")));
    }

    @Test
    void patchWithoutChangesRecordsNothing() throws Exception {
        String node = newNode(UUID.randomUUID());

        mvc.perform(patch(API + "/nodes/" + node)
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());

        mvc.perform(get(API + "/nodes/" + node + "/edit-log")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void availabilityChangeRecordsAvailable() throws Exception {
        String node = newNode(UUID.randomUUID());

        mvc.perform(patch(API + "/nodes/" + node + "/availability")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"available\":false}"))
                .andExpect(status().isOk());

        mvc.perform(get(API + "/nodes/" + node + "/edit-log")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].changed_fields").value(hasItem("available")));
    }

    @Test
    void rulesChangeRecordsPrerequisites() throws Exception {
        UUID challenge = UUID.randomUUID();
        String prerequisite = newNode(challenge);
        String node = newNode(challenge);

        mvc.perform(patch(API + "/nodes/" + node + "/rules")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"AND\",\"prerequisite_node_ids\":[\"" + prerequisite + "\"]}"))
                .andExpect(status().isOk());

        mvc.perform(get(API + "/nodes/" + node + "/edit-log")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].changed_fields").value(hasItem("prerequisiteNodeIds")));
    }

    @Test
    void strangerCannotReadTheLog() throws Exception {
        String node = newNode(UUID.randomUUID());
        lenient().when(ownership.isOwner(any(), any())).thenReturn(false);

        mvc.perform(get(API + "/nodes/" + node + "/edit-log")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isForbidden());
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

    @ParameterizedTest
    @ValueSource(strings = {"[]", "[\"XP_MULTIPLIER\"]"})
    void itemEffectsCanReturnToInheritanceFromEmptyOrExplicitSelection(String selection) throws Exception {
        String node = newNode(UUID.randomUUID());
        mvc.perform(patch(API + "/nodes/" + node + "/allowed-item-effects")
                .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"allowed_item_effects\":" + selection + "}"))
                .andExpect(status().isOk());

        mvc.perform(patch(API + "/nodes/" + node + "/allowed-item-effects")
                .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                .contentType(MediaType.APPLICATION_JSON).content("{\"allowed_item_effects\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.allowed_item_effects").doesNotExist());

        assertNull(nodes.findById(UUID.fromString(node)).orElseThrow().getAllowedItemEffects());
        mvc.perform(get(API + "/nodes/" + node + "/edit-log")
                .with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].changed_fields").value(hasItem("allowedItemEffects")));
    }

    @Test
    void theTeachersChoiceOfItemEffectsIsMarkedAsDecidedAndInheritingClearsIt() throws Exception {
        String node = newNode(UUID.randomUUID());
        mvc.perform(patch(API + "/nodes/" + node + "/allowed-item-effects")
                .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                .contentType(MediaType.APPLICATION_JSON).content("{\"allowed_item_effects\":[\"XP_MULTIPLIER\"]}"))
                .andExpect(status().isOk());
        assertTrue(nodes.findById(UUID.fromString(node)).orElseThrow().isItemEffectsDecided());

        mvc.perform(patch(API + "/nodes/" + node + "/allowed-item-effects")
                .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                .contentType(MediaType.APPLICATION_JSON).content("{\"allowed_item_effects\":null}"))
                .andExpect(status().isOk());
        assertFalse(nodes.findById(UUID.fromString(node)).orElseThrow().isItemEffectsDecided());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"allowed_item_effects\":[\"\"]}"})
    void missingOrBlankItemEffectsAreStillRejected(String body) throws Exception {
        String node = newNode(UUID.randomUUID());
        mvc.perform(patch(API + "/nodes/" + node + "/allowed-item-effects")
                .with(actingAs(Roles.COURSE_PROFESSOR, professor))
                .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        assertNull(nodes.findById(UUID.fromString(node)).orElseThrow().getAllowedItemEffects());
    }

    private String newNode(UUID challenge) throws Exception {
        return newNode(challenge, "n-" + UUID.randomUUID(), "");
    }

    private String newNode(UUID challenge, String name, String extra) throws Exception {
        if (section == null) {
            section = create(API + "/courses/" + course + "/sections", "{\"name\":\"Unit\",\"sort_order\":1}");
        }
        return create(API + "/sections/" + section + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"" + name + "\",\"sort_order\":1,\"challenge_id\":\""
                        + challenge + "\",\"lives_policy\":\"STANDARD\",\"mandatory\":true" + extra + "}");
    }

    private String newContentNode() throws Exception {
        if (section == null) {
            section = create(API + "/courses/" + course + "/sections", "{\"name\":\"Unit\",\"sort_order\":1}");
        }
        return create(API + "/sections/" + section + "/nodes",
                "{\"type\":\"CONTENT\",\"name\":\"c-" + UUID.randomUUID() + "\",\"sort_order\":1,"
                        + "\"lives_policy\":\"STANDARD\",\"mandatory\":true}");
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
