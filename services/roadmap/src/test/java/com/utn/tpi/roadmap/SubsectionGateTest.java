package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.rules.RuleGap;
import com.utn.tpi.roadmap.services.GateService;
import com.utn.tpi.roadmap.services.SectionPrerequisiteService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-58.2 (HU-58 CA6, fase 1): contención de las subsecciones en el gate.
 * Completar una unidad exige sus obligatorios y los de sus zonas visibles, y
 * entrar a una zona exige poder entrar a su unidad (la regla del padre más
 * la de la zona). Contra H2 con el editor y el gate reales.
 */
@SpringBootTest
@DisplayName("Subsecciones en el gate")
class SubsectionGateTest {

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
        when(ownership.isInOrganization(any(UUID.class), eq(TestOrganization.ID))).thenReturn(true);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenAnswer(call -> Optional.of(
                new MotorChallengeDetail(call.getArgument(0), "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, professor)));
        lenient().when(inventory.fetchLives(any(), any()))
                .thenAnswer(call -> new StudentLives(call.getArgument(0), call.getArgument(1), 2, 0));
        enroll();
    }

    @Nested
    @DisplayName("completar la unidad padre")
    class ParentCompletion {

        @Test
        void aParentWithoutOwnNodesIsNotCompleteWhileItsZoneIsPending() throws Exception {
            String parent = newSection("Unidad 1", 1);
            String zone = newSubsection("Zona A", 1, parent);
            String zoneNode = createNode(zone, true);
            String next = challengeAfter(parent);

            assertBlocked(next, GateReason.UNIT_PREREQUISITE_PENDING);
            assertThat(unitRules.isComplete(UUID.fromString(parent), student)).isFalse();

            pass(zoneNode);

            assertThat(unitRules.isComplete(UUID.fromString(parent), student)).isTrue();
            assertEligible(next);
        }

        @Test
        void theParentNeedsItsOwnMandatoryNodesAndThoseOfEveryZone() throws Exception {
            String parent = newSection("Unidad 1", 1);
            String own = createNode(parent, true);
            String zoneA = newSubsection("Zona A", 1, parent);
            String nodeA = createNode(zoneA, true);
            String zoneB = newSubsection("Zona B", 2, parent);
            String nodeB = createNode(zoneB, true);
            String next = challengeAfter(parent);

            pass(own);
            pass(nodeA);
            assertBlocked(next, GateReason.UNIT_PREREQUISITE_PENDING);

            pass(nodeB);
            assertEligible(next);
        }

        @Test
        void theZonesDoNotReplaceTheOwnMandatoryNodesOfTheParent() throws Exception {
            String parent = newSection("Unidad 1", 1);
            String own = createNode(parent, true);
            String zone = newSubsection("Zona A", 1, parent);
            pass(createNode(zone, true));

            assertThat(unitRules.isComplete(UUID.fromString(parent), student)).isFalse();

            pass(own);
            assertThat(unitRules.isComplete(UUID.fromString(parent), student)).isTrue();
        }

        @Test
        void anOptionalNodeOfAZoneDoesNotCount() throws Exception {
            String parent = newSection("Unidad 1", 1);
            String zone = newSubsection("Zona A", 1, parent);
            createNode(zone, false);

            assertThat(unitRules.isComplete(UUID.fromString(parent), student)).isTrue();
        }

        @Test
        void aHiddenZoneDoesNotCountBecauseTheStudentNeverGetsIt() throws Exception {
            String parent = newSection("Unidad 1", 1);
            String zone = newSubsection("Zona oculta", 1, parent);
            createNode(zone, true);
            String next = challengeAfter(parent);

            hide(zone);

            assertThat(unitRules.isComplete(UUID.fromString(parent), student)).isTrue();
            assertEligible(next);
        }

        @Test
        void aRemovedZoneDoesNotCount() throws Exception {
            String parent = newSection("Unidad 1", 1);
            String zone = newSubsection("Zona dada de baja", 1, parent);
            createNode(zone, true);

            mvc.perform(delete(API + "/sections/" + zone).with(professor())).andExpect(status().isNoContent());

            assertThat(unitRules.isComplete(UUID.fromString(parent), student)).isTrue();
        }

        @Test
        void completingAZoneAloneDoesNotCompleteItsSisters() throws Exception {
            String parent = newSection("Unidad 1", 1);
            String zoneA = newSubsection("Zona A", 1, parent);
            pass(createNode(zoneA, true));
            String zoneB = newSubsection("Zona B", 2, parent);
            createNode(zoneB, true);

            assertThat(unitRules.isComplete(UUID.fromString(zoneA), student)).isTrue();
            assertThat(unitRules.isComplete(UUID.fromString(zoneB), student)).isFalse();
            assertThat(unitRules.isComplete(UUID.fromString(parent), student)).isFalse();
        }
    }

    @Nested
    @DisplayName("entrar a una zona")
    class ZoneEntry {

        @Test
        void aZoneIsClosedWhileItsParentIsClosed() throws Exception {
            String first = newSection("Unidad 1", 1);
            String required = createNode(first, true);
            String parent = nextUnitRequiring(first);
            String zone = newSubsection("Zona A", 1, parent);
            String zoneNode = createNode(zone, true);

            assertBlocked(zoneNode, GateReason.UNIT_PREREQUISITE_PENDING);

            pass(required);
            assertEligible(zoneNode);
        }

        @Test
        void whatTheZoneMissesIsWhatItsParentMisses() throws Exception {
            String first = newSection("Unidad 1", 1);
            createNode(first, true);
            String parent = nextUnitRequiring(first);
            String zone = newSubsection("Zona A", 1, parent);

            Optional<RuleGap> gap = readOnly(() -> unitRules.gapOf(UUID.fromString(zone), student));

            assertThat(gap).isPresent();
            assertThat(gap.get().missingElements()).containsExactly(UUID.fromString(first));
        }

        @Test
        void aZoneAlsoNeedsItsOwnRuleOnceTheParentIsOpen() throws Exception {
            String other = newSection("Unidad previa", 1);
            String otherNode = createNode(other, true);
            String parent = newSection("Unidad 2", 2);
            String zone = newSubsection("Zona A", 1, parent);
            String zoneNode = createNode(zone, true);
            rules(zone, other);

            assertBlocked(zoneNode, GateReason.UNIT_PREREQUISITE_PENDING);
            assertThat(readOnly(() -> unitRules.gapOf(UUID.fromString(zone), student)).orElseThrow()
                    .missingElements()).containsExactly(UUID.fromString(other));

            pass(otherNode);
            assertEligible(zoneNode);
        }

        @Test
        void theParentNodesStayOpenWhenOnlyTheZoneHasARule() throws Exception {
            String other = newSection("Unidad previa", 1);
            createNode(other, true);
            String parent = newSection("Unidad 2", 2);
            String parentNode = createNode(parent, true);
            String zone = newSubsection("Zona A", 1, parent);
            String zoneNode = createNode(zone, true);
            rules(zone, other);

            assertEligible(parentNode);
            assertBlocked(zoneNode, GateReason.UNIT_PREREQUISITE_PENDING);
        }

        @Test
        void aStudentAlreadyInsideTheZoneStaysInsideWhenTheParentGetsARule() throws Exception {
            String first = newSection("Unidad 1", 1);
            createNode(first, true);
            String parent = newSection("Unidad 2", 2);
            String zone = newSubsection("Zona A", 1, parent);
            String passed = createNode(zone, true);
            String pending = createNode(zone, true);
            pass(passed);

            rules(parent, first);

            assertEligible(pending);
        }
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

    private String nextUnitRequiring(String requiredUnit) throws Exception {
        String next = newSection("Siguiente " + UUID.randomUUID(), 9);
        createNode(next, true);
        rules(next, requiredUnit);
        return next;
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
