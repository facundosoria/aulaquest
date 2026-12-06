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
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.SectionRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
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

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-58.2 (HU-58 CA6, fase 2): lo que le falta al alumno (T-59.5) nombra las
 * subsecciones. Cuando la regla de una unidad exige una zona, {@code unit_missing}
 * la sigue listando en {@code missing_elements} y suma {@code missing_subsections}
 * con la zona y su unidad. Contra H2 con el avance real del alumno.
 */
@SpringBootTest
@DisplayName("Lo que le falta al alumno con subsecciones")
class SubsectionMissingTest {

    private static final String API = "/api/roadmap";

    private static final String UNIT_PENDING = "unit_prerequisite_pending";

    private static final String UNIT_MISSING = "unit_missing";

    private static final String ZONES = "missing_subsections";

    @Autowired
    private WebApplicationContext context;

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
    private MotorCatalogClient motorCatalog;

    @MockitoBean
    private InventoryClient inventory;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(ownership.isInOrganization(any(UUID.class), eq(TestOrganization.ID))).thenReturn(true);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenAnswer(call -> Optional.of(
                new MotorChallengeDetail(call.getArgument(0), "PUBLISHED", NodeType.PRACTICAL_CHALLENGE, professor)));
        lenient().when(inventory.fetchLives(any(), any()))
                .thenAnswer(call -> new StudentLives(call.getArgument(0), call.getArgument(1), 3, 0));
    }

    @Test
    void aUnitThatRequiresAZoneNamesTheZoneAndItsUnit() throws Exception {
        String first = newSection("Unidad 1", 1);
        String zone = newSubsection("1.2", 2, first);
        createNode(zone);
        String second = newSection("Unidad 2", 2);
        String target = createNode(second);
        flat(second, "AND", zone);
        UUID student = enroll(0);

        Map<String, Object> view = nodeOf(student, target);

        assertThat(view.get("block_reason")).isEqualTo(UNIT_PENDING);
        assertThat(view).doesNotContainKey("missing");
        assertThat(view.get(UNIT_MISSING)).isEqualTo(gap("AND", List.of(zone), List.of(), List.of(
                Map.of("section_id", zone, "parent_section_id", first))));
    }

    @Test
    void aRuleWithoutZonesKeepsTheContractOfT595() throws Exception {
        String first = newSection("Unidad 1", 1);
        createNode(first);
        String second = newSection("Unidad 2", 2);
        String target = createNode(second);
        flat(second, "AND", first);

        Map<String, Object> missing = unitMissingOf(enroll(0), target);

        assertThat(missing).doesNotContainKey(ZONES);
        assertThat(missing.get("missing_elements")).isEqualTo(List.of(first));
    }

    @Test
    void eachGroupNamesItsOwnZones() throws Exception {
        String first = newSection("Unidad 1", 1);
        String zoneA = newSubsection("1.1", 1, first);
        createNode(zoneA);
        String second = newSection("Unidad 2", 2);
        String zoneB = newSubsection("2.1", 1, second);
        createNode(zoneB);
        String root = newSection("Unidad 0", 3);
        createNode(root);
        String third = newSection("Unidad 3", 4);
        String target = createNode(third);
        rule(third, "{\"op\":\"AND\",\"operands\":[" + leaf(root) + ",{\"op\":\"OR\",\"operands\":["
                + leaf(zoneA) + "," + leaf(zoneB) + "]}]}");

        Map<String, Object> missing = unitMissingOf(enroll(0), target);

        assertThat(missing).doesNotContainKey(ZONES);
        assertThat(missing.get("missing_elements")).isEqualTo(List.of(root));
        assertThat(missing.get("missing_groups")).isEqualTo(List.of(gap("OR", List.of(zoneA, zoneB), List.of(),
                List.of(Map.of("section_id", zoneA, "parent_section_id", first),
                        Map.of("section_id", zoneB, "parent_section_id", second)))));
    }

    @Test
    void onlyTheZonesThatStillMissAreNamed() throws Exception {
        String first = newSection("Unidad 1", 1);
        String zoneA = newSubsection("1.1", 1, first);
        String nodeA = createNode(zoneA);
        String zoneB = newSubsection("1.2", 2, first);
        createNode(zoneB);
        String second = newSection("Unidad 2", 2);
        String target = createNode(second);
        flat(second, "AND", zoneA, zoneB);

        Map<String, Object> missing = unitMissingOf(enroll(0, nodeA), target);

        assertThat(missing.get("missing_elements")).isEqualTo(List.of(zoneB));
        assertThat(missing.get(ZONES)).isEqualTo(List.of(Map.of("section_id", zoneB, "parent_section_id", first)));
    }

    @Test
    void passingTheZoneLeavesNothingMissing() throws Exception {
        String first = newSection("Unidad 1", 1);
        String zone = newSubsection("1.2", 2, first);
        String zoneNode = createNode(zone);
        String second = newSection("Unidad 2", 2);
        String target = createNode(second);
        flat(second, "AND", zone);

        Map<String, Object> view = nodeOf(enroll(0, zoneNode), target);

        assertThat(view.get("status")).isEqualTo("enabled");
        assertThat(view).doesNotContainKey(UNIT_MISSING);
    }

    @Test
    void aZoneBlockedByItsParentNamesWhatTheParentMisses() throws Exception {
        String first = newSection("Unidad 1", 1);
        String required = newSubsection("1.1", 1, first);
        createNode(required);
        String second = newSection("Unidad 2", 2);
        String zone = newSubsection("2.1", 1, second);
        String target = createNode(zone);
        flat(second, "AND", required);

        Map<String, Object> missing = unitMissingOf(enroll(0), target);

        assertThat(missing.get("missing_elements")).isEqualTo(List.of(required));
        assertThat(missing.get(ZONES)).isEqualTo(List.of(Map.of("section_id", required, "parent_section_id", first)));
    }

    @Test
    void aZoneThatRequiresASisterNamesTheSister() throws Exception {
        String unit = newSection("Unidad 1", 1);
        String zoneA = newSubsection("1.1", 1, unit);
        createNode(zoneA);
        String zoneB = newSubsection("1.2", 2, unit);
        String target = createNode(zoneB);
        flat(zoneB, "AND", zoneA);

        Map<String, Object> missing = unitMissingOf(enroll(0), target);

        assertThat(missing.get(ZONES)).isEqualTo(List.of(Map.of("section_id", zoneA, "parent_section_id", unit)));
    }

    @Test
    void theXpOfAGroupTravelsNextToTheZones() throws Exception {
        String first = newSection("Unidad 1", 1);
        String zone = newSubsection("1.2", 2, first);
        createNode(zone);
        String second = newSection("Unidad 2", 2);
        String target = createNode(second);
        rule(second, "{\"op\":\"AND\",\"min_xp\":300,\"operands\":[" + leaf(zone) + "]}");

        Map<String, Object> missing = unitMissingOf(enroll(120), target);

        assertThat(missing.get("missing_xp")).isEqualTo(180);
        assertThat(missing.get(ZONES)).isEqualTo(List.of(Map.of("section_id", zone, "parent_section_id", first)));
    }

    @Test
    void aHiddenZoneIsPrunedAndNotNamed() throws Exception {
        String first = newSection("Unidad 1", 1);
        String hidden = newSubsection("1.1", 1, first);
        createNode(hidden);
        String shown = newSubsection("1.2", 2, first);
        createNode(shown);
        String second = newSection("Unidad 2", 2);
        String target = createNode(second);
        flat(second, "AND", hidden, shown);
        hide(hidden);

        Map<String, Object> missing = unitMissingOf(enroll(0), target);

        assertThat(missing.get("missing_elements")).isEqualTo(List.of(shown));
        assertThat(missing.get(ZONES)).isEqualTo(List.of(Map.of("section_id", shown, "parent_section_id", first)));
    }

    @Test
    void aZoneOfAHiddenUnitIsPrunedLikeTheUnit() throws Exception {
        String hiddenUnit = newSection("Unidad oculta", 1);
        String zone = newSubsection("1.1", 1, hiddenUnit);
        createNode(zone);
        String root = newSection("Unidad 0", 2);
        createNode(root);
        String second = newSection("Unidad 2", 3);
        String target = createNode(second);
        flat(second, "AND", zone, root);
        hide(hiddenUnit);

        Map<String, Object> missing = unitMissingOf(enroll(0), target);

        assertThat(missing.get("missing_elements")).isEqualTo(List.of(root));
        assertThat(missing).doesNotContainKey(ZONES);
    }

    @Test
    void theRuleOfANodeNeverNamesZones() throws Exception {
        String unit = newSection("Unidad 1", 1);
        String zone = newSubsection("1.1", 1, unit);
        String required = createNode(zone);
        String target = createNode(zone);
        mvc.perform(json(patch(API + "/nodes/" + target + "/rules"),
                        "{\"mode\":\"AND\",\"prerequisite_node_ids\":[\"" + required + "\"]}"))
                .andExpect(status().isOk());

        Map<String, Object> view = nodeOf(enroll(0), target);

        assertThat(view.get("block_reason")).isEqualTo("prerequisite_pending");
        @SuppressWarnings("unchecked")
        Map<String, Object> missing = (Map<String, Object>) view.get("missing");
        assertThat(missing.get("missing_elements")).isEqualTo(List.of(required));
        assertThat(missing).doesNotContainKey(ZONES);
    }

    private static Map<String, Object> gap(String op, List<String> elements, List<Object> groups,
                                           List<Map<String, String>> zones) {
        return Map.of("op", op, "missing_xp", 0, "missing_elements", elements, "missing_groups", groups,
                ZONES, zones);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> unitMissingOf(UUID student, String nodeId) throws Exception {
        Map<String, Object> view = nodeOf(student, nodeId);
        assertThat(view.get("block_reason")).isEqualTo(UNIT_PENDING);
        return (Map<String, Object>) view.get(UNIT_MISSING);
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
        assertThat(found).as("el nodo debe aparecer una sola vez").hasSize(1);
        return found.getFirst();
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

    private void hide(String sectionId) {
        new TransactionTemplate(transactions).executeWithoutResult(status ->
                sections.findById(UUID.fromString(sectionId)).ifPresent(section -> section.setVisible(false)));
    }

    private void flat(String sectionId, String mode, String... required) throws Exception {
        mvc.perform(json(patch(API + "/sections/" + sectionId + "/rules"), "{\"mode\":\"" + mode
                        + "\",\"prerequisite_section_ids\":[\"" + String.join("\",\"", required) + "\"]}"))
                .andExpect(status().isOk());
    }

    private void rule(String sectionId, String tree) throws Exception {
        mvc.perform(json(patch(API + "/sections/" + sectionId + "/rules"), "{\"rule\":" + tree + "}"))
                .andExpect(status().isOk());
    }

    private static String leaf(String elementId) {
        return "{\"element_id\":\"" + elementId + "\"}";
    }

    private String newSection(String name, int order) throws Exception {
        return create(API + "/courses/" + course + "/sections",
                "{\"name\":\"" + name + "\",\"sort_order\":" + order + "}");
    }

    private String newSubsection(String name, int order, String parentId) throws Exception {
        return create(API + "/courses/" + course + "/sections",
                "{\"name\":\"" + name + "\",\"sort_order\":" + order + ",\"parent_section_id\":\"" + parentId + "\"}");
    }

    private String createNode(String sectionId) throws Exception {
        return create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"n-" + UUID.randomUUID() + "\",\"sort_order\":1,"
                        + "\"challenge_id\":\"" + UUID.randomUUID() + "\",\"mandatory\":true,"
                        + "\"lives_policy\":\"STANDARD\"}");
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
