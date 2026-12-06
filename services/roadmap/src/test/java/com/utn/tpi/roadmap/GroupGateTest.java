package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.models.NodeType;
import java.util.Optional;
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
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.SectionEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.ContentReadingRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-44 (T-44.3): el gate y las rutas que modifican progreso rechazan una
 * unidad que no es de ninguna comisión del alumno. Stack HTTP real con el flag
 * {@code roadmap-by-group} encendido; Courses sale de los dobles en memoria.
 * Criterio de la tarea: alumno de dos comisiones y un nodo de una tercera.
 */
@SpringBootTest
class GroupGateTest {

    private static final String API = "/api/roadmap";

    private static final String REASON = "$.data.reason";

    private static final String ELIGIBLE = "$.data.eligible";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private SectionRepository sections;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private ContentReadingRepository contentReadings;

    /** Doble de comisiones publicado por {@code StubClientsConfiguration} (mode=stub). */
    @Autowired
    private CourseGroupsClient courseGroupsClient;

    /** Doble de restricciones publicado por {@code StubClientsConfiguration} (mode=stub). */
    @Autowired
    private CourseRestrictionsClient courseRestrictionsClient;

    @MockitoBean
    private CohortOwnershipClient ownership;

    @MockitoBean
    private MotorCatalogClient motorCatalog;

    @MockitoBean
    private InventoryClient inventory;

    private MockMvc mvc;

    private InMemoryCourseGroupsClient courseGroups;

    private InMemoryCourseRestrictionsClient courseRestrictions;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private final CourseGroup group2w1 = new CourseGroup(UUID.randomUUID(), "2W1");

    private final CourseGroup group2w2 = new CourseGroup(UUID.randomUUID(), "2W2");

    private final CourseGroup group2w3 = new CourseGroup(UUID.randomUUID(), "2W3");

    private final UUID activityId = UUID.randomUUID();

    private Unit unitOf2w2;

    private Unit unitOf2w3;

    private Unit commonUnit;

    private Unit manualUnit;

    /** Unidad general cuya lectura está vinculada a una actividad de Courses (content_id). */
    private Unit activityUnit;

    /** Unidad del roadmap con una lectura y un desafío. */
    private record Unit(UUID courseSectionId, String readingId, String challengeId) {
    }

    /** El alumno está en 2W1 y 2W2; hay una unidad de 2W2, una de 2W3, una común y una manual. */
    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        courseGroups = (InMemoryCourseGroupsClient) courseGroupsClient;
        courseRestrictions = (InMemoryCourseRestrictionsClient) courseRestrictionsClient;
        courseGroups.reset();
        courseRestrictions.reset();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        lenient().when(motorCatalog.findChallenge(any())).thenReturn(Optional.of(
                new MotorChallengeDetail(UUID.randomUUID(), "PUBLISHED",
                        NodeType.PRACTICAL_CHALLENGE, professor)));
        lenient().when(inventory.fetchLives(any(), any()))
                .thenAnswer(invocation -> new StudentLives(invocation.getArgument(0), invocation.getArgument(1), 3, 0));
        unitOf2w2 = unit(1, UUID.randomUUID());
        unitOf2w3 = unit(2, UUID.randomUUID());
        commonUnit = unit(3, UUID.randomUUID());
        manualUnit = unit(4, null);
        activityUnit = unit(5, UUID.randomUUID());
        NodeEntity linkedReading = nodes.findById(UUID.fromString(activityUnit.readingId())).orElseThrow();
        linkedReading.setContentId(activityId);
        nodes.save(linkedReading);
        courseRestrictions.restrict(unitOf2w2.courseSectionId(), Operator.ANY, group2w2.id());
        courseRestrictions.restrict(unitOf2w3.courseSectionId(), Operator.ANY, group2w3.id());
        courseRestrictions.restrictActivity(activityId, Operator.ANY, group2w3.id());
        courseGroups.addGroup(course, group2w3);
        courseGroups.assign(course, student, group2w1, group2w2);
        enroll(true);
    }

    @Test
    @DisplayName("criterio T-44.3: alumno de 2W1 y 2W2 con un nodo de 2W3 recibe group_restricted")
    void gateRejectsANodeOfAThirdGroup() throws Exception {
        gate(unitOf2w3.challengeId()).andExpect(status().isOk())
                .andExpect(jsonPath(ELIGIBLE).value(false))
                .andExpect(jsonPath(REASON).value("group_restricted"));
    }

    @Test
    @DisplayName("el gate habilita un nodo de cualquiera de las comisiones del alumno, sin elegir ninguna")
    void gateAllowsANodeOfAnyOfTheStudentsGroups() throws Exception {
        gate(unitOf2w2.challengeId()).andExpect(status().isOk())
                .andExpect(jsonPath(ELIGIBLE).value(true))
                .andExpect(jsonPath(REASON).value((Object) null));
    }

    @Test
    @DisplayName("las unidades generales y las manuales no se bloquean por comisión")
    void gateAllowsGeneralAndManualUnits() throws Exception {
        gate(commonUnit.challengeId()).andExpect(status().isOk()).andExpect(jsonPath(ELIGIBLE).value(true));
        gate(manualUnit.challengeId()).andExpect(status().isOk()).andExpect(jsonPath(ELIGIBLE).value(true));
    }

    @Test
    @DisplayName("un alumno sin comisión no entra a una unidad con comisiones, pero sí a las generales")
    void studentWithoutGroupsOnlyReachesGeneralUnits() throws Exception {
        courseGroups.assign(course, student);

        gate(unitOf2w2.challengeId()).andExpect(status().isOk())
                .andExpect(jsonPath(REASON).value("group_restricted"));
        gate(commonUnit.challengeId()).andExpect(status().isOk()).andExpect(jsonPath(ELIGIBLE).value(true));
    }

    @Test
    @DisplayName("sin matrícula activa responde not_enrolled antes de mirar comisiones, aunque Courses esté caído")
    void notEnrolledWinsAndDoesNotNeedCourses() throws Exception {
        StudentCourseEntity state = studentCourses.findByCourseCohortIdAndStudentId(course, student).orElseThrow();
        state.setActive(false);
        studentCourses.save(state);
        courseRestrictions.setUnavailable(true);
        courseGroups.setUnavailable(true);

        gate(unitOf2w3.challengeId()).andExpect(status().isOk())
                .andExpect(jsonPath(ELIGIBLE).value(false))
                .andExpect(jsonPath(REASON).value("not_enrolled"));
    }

    @Test
    @DisplayName("una unidad cuya sección Courses no encuentra responde 403, sin motivo de gate ni acceso")
    void unresolvedUnitIsForbidden() throws Exception {
        courseRestrictions.markMissing(commonUnit.courseSectionId());

        gate(commonUnit.challengeId()).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.reason").doesNotExist());
    }

    @Test
    @DisplayName("si Courses no responde, el gate informa origin_unavailable: ni habilita ni inventa group_restricted")
    void coursesOutageIsOriginUnavailable() throws Exception {
        courseRestrictions.setUnavailable(true);

        gate(unitOf2w2.challengeId()).andExpect(status().isOk())
                .andExpect(jsonPath(ELIGIBLE).value(false))
                .andExpect(jsonPath("$.data.reason").value("origin_unavailable"));

        courseRestrictions.setUnavailable(false);
        courseGroups.setUnavailable(true);

        gate(unitOf2w2.challengeId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reason").value("origin_unavailable"));
        gate(manualUnit.challengeId()).andExpect(status().isOk()).andExpect(jsonPath(ELIGIBLE).value(true));
    }

    @Test
    @DisplayName("read: no se puede registrar la lectura de una unidad de otra comisión, y no queda guardada")
    void readIsForbiddenOnAUnitOfAnotherGroup() throws Exception {
        read(unitOf2w3.readingId()).andExpect(status().isForbidden());
        assertThat(contentReadings.countByStudentIdAndNodeId(student, UUID.fromString(unitOf2w3.readingId())))
                .isZero();

        read(unitOf2w2.readingId()).andExpect(status().isOk());
        assertThat(contentReadings.countByStudentIdAndNodeId(student, UUID.fromString(unitOf2w2.readingId())))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("el gate y read tampoco conceden acceso a una unidad no resuelta ni con Courses caído")
    void eligibilityAndReadNeverGrantAccessOnMissingInformation() throws Exception {
        courseRestrictions.markMissing(commonUnit.courseSectionId());

        gate(commonUnit.challengeId()).andExpect(status().isForbidden());
        read(commonUnit.readingId()).andExpect(status().isForbidden());

        courseRestrictions.setUnavailable(true);

        // El gate informa el motivo; la lectura no es el gate y sigue siendo un 503.
        gate(unitOf2w2.challengeId()).andExpect(status().isOk())
                .andExpect(jsonPath(ELIGIBLE).value(false))
                .andExpect(jsonPath("$.data.reason").value("origin_unavailable"));
        read(unitOf2w2.readingId()).andExpect(status().isServiceUnavailable());
        assertThat(contentReadings.countByStudentIdAndNodeId(student, UUID.fromString(unitOf2w2.readingId())))
                .isZero();
    }

    @Test
    @DisplayName("el content_id del nodo no se usa como course_activity_id: la actividad no bloquea, solo la sección")
    void contentIdIsNotTreatedAsCourseActivityId() throws Exception {
        // setUp registra una restricción de actividad (2W3) sobre el content_id del nodo. Si el
        // gate la consultara, el alumno (2W1/2W2) quedaría restringido. Como el nodo no tiene un
        // course_activity_id real, el gate no consulta la actividad y la sección general permite.
        gate(activityUnit.readingId()).andExpect(status().isOk()).andExpect(jsonPath(ELIGIBLE).value(true));
        read(activityUnit.readingId()).andExpect(status().isOk());
    }

    private ResultActions gate(String nodeId) throws Exception {
        return mvc.perform(get(API + "/courses/" + course + "/students/" + student + "/nodes/" + nodeId
                + "/eligibility").with(actingAsService()));
    }

    private ResultActions read(String nodeId) throws Exception {
        return mvc.perform(post(API + "/nodes/" + nodeId + "/read").with(actingAs(Roles.STUDENT, student)));
    }

    private void enroll(boolean active) {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(active);
        state.setLives(3);
        studentCourses.save(state);
    }

    /** Crea una unidad con una lectura y un desafío; con {@code courseSectionId} queda anclada a Courses. */
    private Unit unit(int sortOrder, UUID courseSectionId) throws Exception {
        String sectionId = create(API + "/courses/" + course + "/sections",
                "{\"name\":\"Unidad " + sortOrder + "\",\"sort_order\":" + sortOrder + "}");
        if (courseSectionId != null) {
            SectionEntity section = sections.findById(UUID.fromString(sectionId)).orElseThrow();
            section.setCourseSectionId(courseSectionId);
            sections.save(section);
        }
        String readingId = create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"CONTENT\",\"name\":\"Lectura " + sortOrder + "\",\"sort_order\":1,\"mandatory\":false,"
                        + "\"resource_url\":\"https://example.com/guia\",\"resource_type\":\"pdf\"}");
        String challengeId = create(API + "/sections/" + sectionId + "/nodes",
                "{\"type\":\"PRACTICAL_CHALLENGE\",\"name\":\"Desafío " + sortOrder
                        + "\",\"sort_order\":2,\"challenge_id\":\"" + UUID.randomUUID() + "\"}");
        return new Unit(courseSectionId, readingId, challengeId);
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    /** Identidad de servicio que inyecta el Gateway para el Motor. */
    private static RequestPostProcessor actingAsService() {
        return request -> {
            request.addHeader("X-Principal-Type", "service");
            request.addHeader("X-Organization-Id", com.utn.tpi.roadmap.support.TestOrganization.ID.toString());
            request.addHeader("X-Service-Id", "challenge-service");
            request.addHeader("X-Service-Scopes", "roadmap.gate.read");
            return request;
        };
    }

    /** Headers que inyecta el Gateway para un usuario. */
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
