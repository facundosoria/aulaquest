package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.SectionGroupRestriction.Operator;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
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
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-44 (T-44.2): recorrido y avance filtrados por la comisión elegida, con el
 * flag {@code roadmap-by-group} encendido y contra el stack HTTP real. Las
 * comisiones y restricciones de Courses salen de los dobles en memoria.
 * Criterio de la tarea: las unidades de otra comisión no aparecen ni cuentan y
 * el XP es el mismo en todas las comisiones.
 */
@SpringBootTest
class GroupRoadmapViewTest {

    private static final String API = "/api/roadmap";

    private static final long XP = 420;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private SectionRepository sections;

    /** Doble de comisiones publicado por {@code StubClientsConfiguration} (mode=stub). */
    @Autowired
    private CourseGroupsClient courseGroupsClient;

    /** Doble de restricciones publicado por {@code StubClientsConfiguration} (mode=stub). */
    @Autowired
    private CourseRestrictionsClient courseRestrictionsClient;

    private InMemoryCourseGroupsClient courseGroups;

    private InMemoryCourseRestrictionsClient courseRestrictions;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    @MockitoBean
    private InventoryClient inventory;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private final CourseGroup group2w1 = new CourseGroup(UUID.randomUUID(), "2W1");

    private final CourseGroup group2w2 = new CourseGroup(UUID.randomUUID(), "2W2");

    private final CourseGroup group2w3 = new CourseGroup(UUID.randomUUID(), "2W3");

    private Unit unitOf2w1;

    private Unit unitOf2w2;

    private Unit unitOf2w3;

    private Unit commonUnit;

    private Unit manualUnit;

    /** Unidad del roadmap con su único nodo. */
    private record Unit(String sectionId, String nodeId) {
    }

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        courseGroups = (InMemoryCourseGroupsClient) courseGroupsClient;
        courseRestrictions = (InMemoryCourseRestrictionsClient) courseRestrictionsClient;
        courseGroups.reset();
        courseRestrictions.reset();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.existsChallenge(any())).thenReturn(true);
        lenient().when(inventory.fetchLives(any(), any()))
                .thenAnswer(invocation -> new StudentLives(invocation.getArgument(0), invocation.getArgument(1), 3, 0));
        unitOf2w1 = unitRestrictedTo(1, group2w1);
        unitOf2w2 = unitRestrictedTo(2, group2w2);
        unitOf2w3 = unitRestrictedTo(3, group2w3);
        commonUnit = unit(4, UUID.randomUUID());
        manualUnit = unit(5, null);
    }

    @Test
    @DisplayName("el recorrido muestra la unidad de la comisión elegida y las generales, nunca la de otra comisión")
    void roadmapShowsOnlyTheUnitsOfTheSelectedGroup() throws Exception {
        enroll(true);
        courseGroups.assign(course, student, group2w1, group2w2);

        mvc.perform(roadmap(group2w1.id()).with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[*].id")
                        .value(contains(unitOf2w1.sectionId(), commonUnit.sectionId(), manualUnit.sectionId())))
                .andExpect(jsonPath("$.data.group_selection.selected_group_id").value(group2w1.id().toString()))
                .andExpect(jsonPath("$.data.group_selection.available_groups[*].name").value(contains("2W1", "2W2")));

        mvc.perform(roadmap(group2w2.id()).with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[*].id")
                        .value(contains(unitOf2w2.sectionId(), commonUnit.sectionId(), manualUnit.sectionId())));
    }

    @Test
    @DisplayName("el avance cuenta solo los nodos de la comisión elegida y el XP es el mismo en todas")
    void progressCountsOnlyTheSelectedGroupAndKeepsTheXp() throws Exception {
        enroll(true);
        courseGroups.assign(course, student, group2w1, group2w2);

        mvc.perform(progress(group2w1.id()).with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.xp_total").value((int) XP))
                .andExpect(jsonPath("$.data.nodes", hasSize(9)))
                .andExpect(jsonPath("$.data.nodes[*].node_id").value(
                        hasItems(unitOf2w1.nodeId(), commonUnit.nodeId(), manualUnit.nodeId())));

        mvc.perform(progress(group2w2.id()).with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.xp_total").value((int) XP))
                .andExpect(jsonPath("$.data.nodes", hasSize(9)))
                .andExpect(jsonPath("$.data.nodes[*].node_id").value(
                        hasItems(unitOf2w2.nodeId(), commonUnit.nodeId(), manualUnit.nodeId())));
    }

    @Test
    @DisplayName("con una sola comisión no hace falta group_id")
    void aSingleGroupIsSelectedByDefault() throws Exception {
        enroll(true);
        courseGroups.assign(course, student, group2w2);

        mvc.perform(roadmap(null).with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.group_selection.selected_group_id").value(group2w2.id().toString()))
                .andExpect(jsonPath("$.data.sections[*].id")
                        .value(contains(unitOf2w2.sectionId(), commonUnit.sectionId(), manualUnit.sectionId())));
        mvc.perform(progress(null).with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nodes", hasSize(9)));
    }

    @Test
    @DisplayName("con varias comisiones y sin group_id responde 400 con las opciones")
    void severalGroupsWithoutSelectionIsBadRequest() throws Exception {
        enroll(true);
        courseGroups.assign(course, student, group2w1, group2w2);

        mvc.perform(roadmap(null).with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Debe seleccionar una comisión."))
                .andExpect(jsonPath("$.available_groups[*].name").value(contains("2W1", "2W2")))
                .andExpect(jsonPath("$.available_groups[0].id").value(group2w1.id().toString()));
        mvc.perform(progress(null).with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("pedir una comisión ajena responde 403 sin exponer membresías")
    void aForeignGroupIsForbidden() throws Exception {
        enroll(true);
        courseGroups.assign(course, student, group2w1);
        courseGroups.addGroup(course, group2w3);

        mvc.perform(roadmap(group2w3.id()).with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.available_groups").doesNotExist());
        mvc.perform(progress(group2w3.id()).with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("un alumno matriculado sin comisión ve solo las unidades generales")
    void enrolledStudentWithoutGroupSeesTheGeneralUnits() throws Exception {
        enroll(true);

        mvc.perform(roadmap(null).with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[*].id")
                        .value(contains(commonUnit.sectionId(), manualUnit.sectionId())))
                .andExpect(jsonPath("$.data.group_selection.available_groups", hasSize(0)))
                .andExpect(jsonPath("$.data.group_selection.selected_group_id").value((Object) null));
    }

    @Test
    @DisplayName("sin matrícula activa responde 403 aunque Courses lo liste en una comisión")
    void withoutActiveEnrollmentIsForbidden() throws Exception {
        enroll(false);
        courseGroups.assign(course, student, group2w1);

        mvc.perform(roadmap(null).with(actingAs(Roles.STUDENT, student))).andExpect(status().isForbidden());
        mvc.perform(progress(null).with(actingAs(Roles.STUDENT, student))).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("una unidad con sección que Courses no encuentra no aparece ni cuenta")
    void unresolvedUnitIsHiddenAndNotCounted() throws Exception {
        enroll(true);
        courseGroups.assign(course, student, group2w1);
        courseRestrictions.markMissing(courseSectionOf(commonUnit));

        mvc.perform(roadmap(null).with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[*].id")
                        .value(contains(unitOf2w1.sectionId(), manualUnit.sectionId())));
        mvc.perform(progress(null).with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nodes", hasSize(6)))
                .andExpect(jsonPath("$.data.nodes[*].node_id")
                        .value(hasItems(unitOf2w1.nodeId(), manualUnit.nodeId())));
    }

    @Test
    @DisplayName("si Courses no responde se informa 503 y no se muestra una vista pública")
    void coursesOutageIsServiceUnavailable() throws Exception {
        enroll(true);
        courseGroups.assign(course, student, group2w1);
        courseRestrictions.setUnavailable(true);

        mvc.perform(roadmap(null).with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isServiceUnavailable());
        mvc.perform(progress(null).with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    @DisplayName("el staff sin comisión ve el recorrido completo y el avance completo, sin selector")
    void staffKeepsTheFullView() throws Exception {
        enroll(true);
        courseGroups.assign(course, student, group2w1, group2w2);

        mvc.perform(roadmap(null).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections", hasSize(5)))
                .andExpect(jsonPath("$.data.group_selection").doesNotExist());
        mvc.perform(progress(group2w1.id()).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nodes", hasSize(15)));
        mvc.perform(progress(null).with(actingAs(Roles.ADMIN, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nodes", hasSize(15)));
    }

    @Test
    @DisplayName("el staff que filtra por comisión ve solo sus unidades, aun con un único roadmap")
    void staffFiltersTheRoadmapByGroup() throws Exception {
        enroll(true);
        courseGroups.assign(course, student, group2w1, group2w2);

        mvc.perform(roadmap(group2w1.id()).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections[*].id")
                        .value(contains(unitOf2w1.sectionId(), commonUnit.sectionId(), manualUnit.sectionId())))
                .andExpect(jsonPath("$.data.group_selection").doesNotExist());
        mvc.perform(roadmap(group2w3.id()).with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isForbidden());
    }

    private MockHttpServletRequestBuilder roadmap(UUID groupId) {
        MockHttpServletRequestBuilder request = get(API + "/courses/" + course);
        return groupId == null ? request : request.param("group_id", groupId.toString());
    }

    private MockHttpServletRequestBuilder progress(UUID groupId) {
        MockHttpServletRequestBuilder request = get(API + "/courses/" + course + "/students/" + student + "/progress");
        return groupId == null ? request : request.param("group_id", groupId.toString());
    }

    private void enroll(boolean active) {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(active);
        state.setLives(3);
        state.setTotalXp(XP);
        studentCourses.save(state);
    }

    private Unit unitRestrictedTo(int sortOrder, CourseGroup group) throws Exception {
        UUID courseSectionId = UUID.randomUUID();
        courseRestrictions.restrict(courseSectionId, Operator.ANY, group.id());
        return unit(sortOrder, courseSectionId);
    }

    /** Crea la unidad con un nodo de contenido; con {@code courseSectionId} queda anclada a Courses. */
    private Unit unit(int sortOrder, UUID courseSectionId) throws Exception {
        String sectionId = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Unidad " + sortOrder + "\",\"sort_order\":" + sortOrder + "}");
        if (courseSectionId != null) {
            SectionEntity section = sections.findById(UUID.fromString(sectionId)).orElseThrow();
            section.setCourseSectionId(courseSectionId);
            sections.save(section);
        }
        String nodeId = create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"CONTENT\",\"name\":\"Lectura " + sortOrder + "\",\"sort_order\":1,\"mandatory\":false,"
                        + "\"resource_url\":\"https://example.com/guia\",\"resource_type\":\"pdf\"}");
        return new Unit(sectionId, nodeId);
    }

    private UUID courseSectionOf(Unit unit) {
        return sections.findById(UUID.fromString(unit.sectionId())).orElseThrow().getCourseSectionId();
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    /** Headers que inyecta el Gateway. */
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
