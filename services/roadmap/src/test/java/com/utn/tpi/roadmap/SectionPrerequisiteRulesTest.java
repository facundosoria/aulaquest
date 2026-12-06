package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.SectionPrerequisiteEntity;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.models.NodeBlockReason;
import com.utn.tpi.roadmap.models.PrerequisiteMode;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.SectionPrerequisiteRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.GateService;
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

import java.util.Set;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Reglas de prerrequisito entre unidades: {@code PATCH /sections/{id}/rules}
 * guarda el modo AND/OR y la lista completa de unidades requisito, el GET del
 * roadmap las expone y el gate bloquea con {@code unit_prerequisite_pending}
 * hasta completar (todos los nodos obligatorios superados) la unidad exigida.
 */
@SpringBootTest
class SectionPrerequisiteRulesTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private SectionPrerequisiteRepository prerequisites;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private GateService gate;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private InventoryClient inventory;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenAnswer(call -> Optional.of(
                new MotorChallengeDetail(call.getArgument(0), "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, professor)));
        lenient().when(inventory.fetchLives(any(), any()))
                .thenAnswer(invocation -> new StudentLives(invocation.getArgument(0), invocation.getArgument(1),
                        2, 0));
    }

    @Test
    void savesTheModeAndTheRequirementsAndAnswersTheEffectiveRule() throws Exception {
        String first = newSection(course, "Unit 1", 1);
        String second = newSection(course, "Unit 2", 2);

        mvc.perform(rules(second, "OR", first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mode").value("OR"))
                .andExpect(jsonPath("$.data.prerequisite_section_ids[0]").value(first));

        assertEquals(Set.of(first), activePrerequisites(second));
        assertEquals(PrerequisiteMode.OR, modeOf(second));
    }

    @Test
    void replacesThePreviousRequirements() throws Exception {
        String first = newSection(course, "Unit 1", 1);
        String second = newSection(course, "Unit 2", 2);
        String third = newSection(course, "Unit 3", 3);
        mvc.perform(rules(third, "AND", first, second)).andExpect(status().isOk());

        mvc.perform(rules(third, "AND", second)).andExpect(status().isOk());

        assertEquals(Set.of(second), activePrerequisites(third));
    }

    @Test
    void anEmptyListLeavesTheUnitWithoutRequirements() throws Exception {
        String first = newSection(course, "Unit 1", 1);
        String second = newSection(course, "Unit 2", 2);
        mvc.perform(rules(second, "AND", first)).andExpect(status().isOk());

        mvc.perform(rules(second, "OR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mode").value("OR"))
                .andExpect(jsonPath("$.data.prerequisite_section_ids").isEmpty());

        assertEquals(Set.of(), activePrerequisites(second));
    }

    @Test
    void rejectsACycleWithConflictAndChangesNothing() throws Exception {
        String first = newSection(course, "Unit 1", 1);
        String second = newSection(course, "Unit 2", 2);
        mvc.perform(rules(first, "AND", second)).andExpect(status().isOk());

        mvc.perform(rules(second, "OR", first)).andExpect(status().isConflict());

        assertEquals(Set.of(), activePrerequisites(second));
        assertEquals(PrerequisiteMode.AND, modeOf(second));
    }

    @Test
    void rejectsAUnitThatRequiresItselfWithBadRequest() throws Exception {
        String first = newSection(course, "Unit 1", 1);

        mvc.perform(rules(first, "AND", first)).andExpect(status().isBadRequest());

        assertEquals(Set.of(), activePrerequisites(first));
    }

    @Test
    void rejectsARequirementThatDoesNotExistWithBadRequest() throws Exception {
        String first = newSection(course, "Unit 1", 1);

        mvc.perform(rules(first, "AND", UUID.randomUUID().toString())).andExpect(status().isBadRequest());

        assertEquals(Set.of(), activePrerequisites(first));
    }

    @Test
    void rejectsARequirementFromAnotherCourseAndKeepsTheCurrentRule() throws Exception {
        String first = newSection(course, "Unit 1", 1);
        String second = newSection(course, "Unit 2", 2);
        String foreign = newSection(UUID.randomUUID(), "Other", 1);
        mvc.perform(rules(second, "AND", first)).andExpect(status().isOk());

        mvc.perform(rules(second, "OR", first, foreign)).andExpect(status().isBadRequest());

        assertEquals(Set.of(first), activePrerequisites(second));
        assertEquals(PrerequisiteMode.AND, modeOf(second));
    }

    @Test
    void aStudentCannotChangeTheRules() throws Exception {
        String first = newSection(course, "Unit 1", 1);
        String second = newSection(course, "Unit 2", 2);

        mvc.perform(rulesAs(Roles.STUDENT, second, "AND", first))
                .andExpect(status().isForbidden());

        assertEquals(Set.of(), activePrerequisites(second));
    }

    @Test
    void anUnknownSectionIsNotFound() throws Exception {
        mvc.perform(rules(UUID.randomUUID().toString(), "AND")).andExpect(status().isNotFound());
    }

    @Test
    void theRoadmapGetExposesTheUnitRules() throws Exception {
        String first = newSection(course, "Unit 1", 1);
        String second = newSection(course, "Unit 2", 2);
        mvc.perform(rules(second, "OR", first)).andExpect(status().isOk());

        mvc.perform(get(API + "/courses/" + course).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[1].id").value(second))
                .andExpect(jsonPath("$.data.sections[1].prerequisite_mode").value("OR"))
                .andExpect(jsonPath("$.data.sections[1].prerequisite_section_ids[0]").value(first))
                .andExpect(jsonPath("$.data.sections[0].prerequisite_mode").value("AND"))
                .andExpect(jsonPath("$.data.sections[0].prerequisite_section_ids").isEmpty());
    }

    @Test
    void theGateBlocksWithUnitPrerequisitePendingUntilTheRequiredUnitIsComplete() throws Exception {
        String first = newSection(course, "Unit 1", 1);
        String required = createNode(first, true);
        String second = newSection(course, "Unit 2", 2);
        String challenge = createNode(second, true);
        mvc.perform(rules(second, "AND", first)).andExpect(status().isOk());
        enroll();

        GateEvaluation blocked = gate.evaluate(course, UUID.fromString(challenge), student);

        assertFalse(blocked.eligible());
        assertEquals(GateReason.UNIT_PREREQUISITE_PENDING, blocked.reason());
        assertEquals(NodeBlockReason.UNIT_PREREQUISITE_PENDING,
                NodeBlockReason.from(GateReason.UNIT_PREREQUISITE_PENDING));

        completedNodes.save(CompletedNodeEntity.builder()
                .studentId(student).nodeId(UUID.fromString(required)).build());

        assertTrue(gate.evaluate(course, UUID.fromString(challenge), student).eligible());
    }

    @Test
    void aMandatoryRecoveryNodeDoesNotBlockItsUnitOrUnitsThatRequireIt() throws Exception {
        String first = newSection(course, "Unit 1", 1);
        String required = createNode(first, true, LivesPolicy.STANDARD, 1);
        createNode(first, true, LivesPolicy.RECOVERY, 2);
        String second = newSection(course, "Unit 2", 2);
        String challenge = createNode(second, true, LivesPolicy.STANDARD);
        mvc.perform(rules(second, "AND", first)).andExpect(status().isOk());
        enroll();
        completedNodes.save(CompletedNodeEntity.builder()
                .studentId(student).nodeId(UUID.fromString(required)).build());

        GateEvaluation result = gate.evaluate(course, UUID.fromString(challenge), student);

        assertTrue(result.eligible());
    }

    private MockHttpServletRequestBuilder rules(String sectionId, String mode, String... prerequisiteIds) {
        return rulesAs(Roles.COURSE_PROFESSOR, sectionId, mode, prerequisiteIds);
    }

    private MockHttpServletRequestBuilder rulesAs(String role, String sectionId, String mode,
                                                  String... prerequisiteIds) {
        String ids = prerequisiteIds.length == 0 ? "" : "\"" + String.join("\",\"", prerequisiteIds) + "\"";
        return patch(API + "/sections/" + sectionId + "/rules").with(actingAs(role, professor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"mode\":\"" + mode + "\",\"prerequisite_section_ids\":[" + ids + "]}");
    }

    private PrerequisiteMode modeOf(String sectionId) {
        return sections.findById(UUID.fromString(sectionId)).orElseThrow().getPrerequisiteMode();
    }

    private Set<String> activePrerequisites(String sectionId) {
        return prerequisites.findBySectionId(UUID.fromString(sectionId)).stream()
                .map(SectionPrerequisiteEntity::getPrerequisiteSectionId)
                .map(UUID::toString)
                .collect(Collectors.toSet());
    }

    private String newSection(UUID courseId, String name, int order) throws Exception {
        return create(API + "/courses/" + courseId + "/sections",
                "{\"name\":\"" + name + "\",\"sort_order\":" + order + "}");
    }

    private String createNode(String sectionId, boolean mandatory) throws Exception {
        return createNode(sectionId, mandatory, LivesPolicy.STANDARD);
    }

    private String createNode(String sectionId, boolean mandatory, LivesPolicy livesPolicy) throws Exception {
        return createNode(sectionId, mandatory, livesPolicy, 1);
    }

    private String createNode(String sectionId, boolean mandatory, LivesPolicy livesPolicy, int sortOrder) throws Exception {
        return create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID() + "\",\"sort_order\":" + sortOrder + ","
                        + "\"challenge_id\":\"" + UUID.randomUUID() + "\",\"mandatory\":" + mandatory
                        + ",\"lives_policy\":\"" + livesPolicy + "\"}");
    }

    private void enroll() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(true);
        studentCourses.save(state);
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
