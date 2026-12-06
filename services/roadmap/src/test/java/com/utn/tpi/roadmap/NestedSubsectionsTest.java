package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.GateService;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-58: zonas dentro de zonas, como en Courses. El roadmap las anida, una
 * sección se completa con todas sus zonas a cualquier profundidad, entrar a
 * una zona exige poder entrar a todos sus ancestros, una zona dentro de una
 * sección oculta no le llega al alumno y ninguna zona exige a un ancestro ni
 * a una descendiente. Contra H2 con el editor y el gate reales.
 */
@SpringBootTest
@DisplayName("Zonas dentro de zonas")
class NestedSubsectionsTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private GateService gate;

    @Autowired
    private SectionPrerequisiteService unitRules;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private PlatformTransactionManager transactions;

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
                .thenAnswer(call -> new StudentLives(call.getArgument(0), call.getArgument(1), 2, 0));
        enroll();
    }

    @Test
    void theRoadmapNestsAZoneInsideItsZone() throws Exception {
        String unit = newSection("Unidad 1", 1);
        String forest = newSubsection("Bosque", 1, unit);
        newSubsection("Claro", 1, forest);

        mvc.perform(get(API + "/courses/" + course).with(professor()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections.length()").value(1))
                .andExpect(jsonPath("$.data.sections[0].subsections[0].name").value("Bosque"))
                .andExpect(jsonPath("$.data.sections[0].subsections[0].subsections[0].name").value("Claro"))
                .andExpect(jsonPath("$.data.sections[0].subsections[0].subsections[0].parent_section_id")
                        .value(forest));
    }

    @Test
    void aUnitIsCompleteOnlyWithTheZonesOfItsZones() throws Exception {
        String unit = newSection("Unidad 1", 1);
        String forest = newSubsection("Bosque", 1, unit);
        String clearing = newSubsection("Claro", 1, forest);
        String deepNode = createNode(clearing, true);
        String next = challengeAfter(unit);

        assertThat(unitRules.isComplete(UUID.fromString(unit), student)).isFalse();
        assertBlocked(next, GateReason.UNIT_PREREQUISITE_PENDING);

        pass(deepNode);

        assertThat(unitRules.isComplete(UUID.fromString(unit), student)).isTrue();
        assertEligible(next);
    }

    @Test
    void enteringADeepZoneNeedsTheRuleOfEveryAncestor() throws Exception {
        String first = newSection("Unidad 1", 1);
        String firstNode = createNode(first, true);
        String second = newSection("Unidad 2", 2);
        rules(second, first);
        String forest = newSubsection("Bosque", 1, second);
        String clearing = newSubsection("Claro", 1, forest);
        String deepNode = createNode(clearing, true);

        assertBlocked(deepNode, GateReason.UNIT_PREREQUISITE_PENDING);

        pass(firstNode);

        assertEligible(deepNode);
    }

    @Test
    void aZoneInsideAHiddenUnitDoesNotReachTheStudent() throws Exception {
        String unit = newSection("Unidad 1", 1);
        String forest = newSubsection("Bosque", 1, unit);
        String clearing = newSubsection("Claro", 1, forest);
        String deepNode = createNode(clearing, true);
        assertEligible(deepNode);

        hide(unit);

        assertThat(readOnly(() -> sections.findById(UUID.fromString(clearing)).orElseThrow().isVisibleToStudent()))
                .isFalse();
        assertThatExceptionOfType(ApiException.class)
                .isThrownBy(() -> gate.evaluate(course, UUID.fromString(deepNode), student))
                .satisfies(error -> assertThat(error.getStatusCode().value()).isEqualTo(404));
    }

    @Test
    void aZoneCannotRequireASectionThatContainsIt() throws Exception {
        String unit = newSection("Unidad 1", 1);
        String forest = newSubsection("Bosque", 1, unit);
        String clearing = newSubsection("Claro", 1, forest);

        mvc.perform(json(patch(API + "/sections/" + clearing + "/rules"),
                        "{\"mode\":\"AND\",\"prerequisite_section_ids\":[\"" + unit + "\"]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_SECTION_PREREQUISITE_CONTAINMENT"));
    }

    @Test
    void aUnitCannotRequireAZoneOfItsZones() throws Exception {
        String unit = newSection("Unidad 1", 1);
        String forest = newSubsection("Bosque", 1, unit);
        String clearing = newSubsection("Claro", 1, forest);

        mvc.perform(json(patch(API + "/sections/" + unit + "/rules"),
                        "{\"mode\":\"AND\",\"prerequisite_section_ids\":[\"" + clearing + "\"]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROADMAP_SECTION_PREREQUISITE_CONTAINMENT"));
    }

    @Test
    void aZoneCanRequireASiblingOfItsParent() throws Exception {
        String unit = newSection("Unidad 1", 1);
        String forest = newSubsection("Bosque", 1, unit);
        String cave = newSubsection("Cueva", 2, unit);
        String clearing = newSubsection("Claro", 1, forest);

        rules(clearing, cave);

        String clearingNode = createNode(clearing, true);
        String caveNode = createNode(cave, true);
        assertBlocked(clearingNode, GateReason.UNIT_PREREQUISITE_PENDING);

        pass(caveNode);

        assertEligible(clearingNode);
    }

    private void assertBlocked(String nodeId, GateReason reason) {
        GateEvaluation evaluation = gate.evaluate(course, UUID.fromString(nodeId), student);
        assertThat(evaluation.eligible()).isFalse();
        assertThat(evaluation.reason()).isEqualTo(reason);
    }

    private void assertEligible(String nodeId) {
        assertThat(gate.evaluate(course, UUID.fromString(nodeId), student).eligible()).isTrue();
    }

    private String challengeAfter(String requiredUnit) throws Exception {
        String next = newSection("Siguiente " + UUID.randomUUID(), 9);
        rules(next, requiredUnit);
        return createNode(next, true);
    }

    private void rules(String sectionId, String requiredUnit) throws Exception {
        mvc.perform(json(patch(API + "/sections/" + sectionId + "/rules"),
                        "{\"mode\":\"AND\",\"prerequisite_section_ids\":[\"" + requiredUnit + "\"]}"))
                .andExpect(status().isOk());
    }

    private void pass(String nodeId) {
        completedNodes.save(CompletedNodeEntity.builder().studentId(student).nodeId(UUID.fromString(nodeId)).build());
    }

    private void hide(String sectionId) {
        new TransactionTemplate(transactions).executeWithoutResult(status ->
                sections.findById(UUID.fromString(sectionId)).ifPresent(section -> section.setVisible(false)));
    }

    private <T> T readOnly(java.util.function.Supplier<T> read) {
        TransactionTemplate template = new TransactionTemplate(transactions);
        template.setReadOnly(true);
        return template.execute(status -> read.get());
    }

    private void enroll() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(true);
        studentCourses.save(state);
    }

    private String newSection(String name, int order) throws Exception {
        return create(API + "/courses/" + course + "/sections",
                "{\"name\":\"" + name + "\",\"sort_order\":" + order + "}");
    }

    private String newSubsection(String name, int order, String parentId) throws Exception {
        return create(API + "/courses/" + course + "/sections",
                "{\"name\":\"" + name + "\",\"sort_order\":" + order + ",\"parent_section_id\":\"" + parentId + "\"}");
    }

    private String createNode(String sectionId, boolean mandatory) throws Exception {
        return create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID() + "\",\"sort_order\":1,"
                        + "\"challenge_id\":\"" + UUID.randomUUID() + "\",\"mandatory\":" + mandatory
                        + ",\"lives_policy\":\"STANDARD\"}");
    }

    private String create(String url, String body) throws Exception {
        String response = mvc.perform(json(post(url), body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.with(professor()).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private RequestPostProcessor professor() {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            request.addHeader("X-User-Id", professor.toString());
            request.addHeader("X-User-Roles", Roles.COURSE_PROFESSOR);
            return request;
        };
    }
}
