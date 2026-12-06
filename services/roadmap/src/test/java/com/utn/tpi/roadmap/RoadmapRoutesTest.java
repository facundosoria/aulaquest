package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.CourseParticipantsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.inventory.InventoryClient;
import com.utn.tpi.roadmap.clients.inventory.StudentLives;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.RoadmapRef;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-17.2 (HT-17, DEC-017): rutas {@code /roadmaps/{roadmapId}/...} junto a las
 * de {@code /courses/{courseId}/...}. Por cada ruta: con el principal responde
 * lo mismo que por curso (con {@code roadmap_id}), un segundo roadmap del curso
 * devuelve sus datos, el usuario sin acceso al curso recibe el mismo 403 que
 * por curso, y un roadmap inexistente o un nodo/sección de otro roadmap, 404.
 * Corre con la vista por comisión encendida (HU-44) para cubrir ese filtro.
 * Base real (Flyway en H2) compartida: cada caso usa su propio curso.
 */
@SpringBootTest
class RoadmapRoutesTest {

    /** Prefijo privado de la API. */
    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private GraphService graphService;

    @Autowired
    private RoadmapRepository roadmaps;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private JdbcTemplate jdbc;

    /** Dueño de la cohorte: solo {@link #professor} en {@link #course}. */
    @MockitoBean
    private CohortOwnershipClient ownership;

    /** Vidas vigentes de Inventario. */
    @MockitoBean
    private InventoryClient inventory;

    /** Comisiones de Courses: el alumno no tiene ninguna. */
    @MockitoBean
    private CourseGroupsClient groups;

    /** Restricciones de Courses: las unidades manuales no tienen. */
    @MockitoBean
    private CourseRestrictionsClient restrictions;

    /** Padrón de Courses: nadie más está inscripto. */
    @MockitoBean
    private CourseParticipantsClient participants;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID otherCourse = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID stranger = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private final UUID outsider = UUID.randomUUID();

    private UUID primaryId;

    private UUID secondaryId;

    private UUID primarySection;

    private UUID secondarySection;

    private UUID foreignSection;

    private UUID primaryNode;

    private UUID secondaryNode;

    private UUID foreignNode;

    /**
     * Curso con su principal y un segundo roadmap, cada uno con una unidad y una
     * lectura obligatoria con material; otro curso con lo mismo; un alumno
     * inscripto y otro no.
     */
    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        when(ownership.isOwner(professor, course)).thenReturn(true);
        when(ownership.isInOrganization(any(UUID.class), any(UUID.class))).thenReturn(true);
        when(inventory.fetchLives(any(), any())).thenAnswer(invocation -> new StudentLives(
                invocation.getArgument(0), invocation.getArgument(1), 3, 0));

        OrganizationContext.withOrganization(TestOrganization.ID, () -> {
            primarySection = graphService.createSection(course, new SectionRequest("Unidad principal", 1)).id();
            primaryId = roadmaps.findByCourseCohortIdAndPrimaryTrue(course).orElseThrow().getId();
            RoadmapEntity second = new RoadmapEntity();
            second.setCourseCohortId(course);
            second.setName("Alternativo");
            secondaryId = roadmaps.saveAndFlush(second).getId();
            secondarySection = graphService.createSection(RoadmapRef.of(second),
                    new SectionRequest("Unidad alternativa", 1)).id();
            foreignSection = graphService.createSection(otherCourse, new SectionRequest("Unidad ajena", 1)).id();

            primaryNode = linkedReading(primarySection, "Lectura principal");
            secondaryNode = linkedReading(secondarySection, "Lectura alternativa");
            foreignNode = linkedReading(foreignSection, "Lectura ajena");

            StudentCourseEntity state = new StudentCourseEntity();
            state.setCourseCohortId(course);
            state.setStudentId(student);
            state.setActive(true);
            studentCourses.save(state);
        });
    }

    /** Estructura: el principal por id es la ruta por curso, con roadmap_id. */
    @Test
    void structureOfThePrimaryMatchesTheCourseRoute() throws Exception {
        for (RequestPostProcessor viewer : new RequestPostProcessor[] {
            actingAs(Roles.COURSE_PROFESSOR, professor), actingAs(Roles.STUDENT, student)}) {
            Object byCourse = ok(API + "/courses/" + course, viewer);

            assertEquals(byCourse, ok(API + "/roadmaps/" + primaryId, viewer));
        }
        read(API + "/roadmaps/" + primaryId, actingAs(Roles.STUDENT, student))
                .andExpect(jsonPath("$.data.roadmap_id").value(primaryId.toString()))
                .andExpect(jsonPath("$.data.id").value(primaryId.toString()))
                .andExpect(jsonPath("$.data.course_id").value(course.toString()))
                .andExpect(jsonPath("$.data.group_selection").exists());
    }

    /** Estructura: un segundo roadmap trae sus unidades, también filtradas por comisión. */
    @Test
    void structureOfASecondRoadmapIsItsOwn() throws Exception {
        for (RequestPostProcessor viewer : new RequestPostProcessor[] {
            actingAs(Roles.COURSE_PROFESSOR, professor), actingAs(Roles.STUDENT, student)}) {
            read(API + "/roadmaps/" + secondaryId, viewer)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.roadmap_id").value(secondaryId.toString()))
                    .andExpect(jsonPath("$.data.course_id").value(course.toString()))
                    .andExpect(jsonPath("$.data.sections.length()").value(1))
                    .andExpect(jsonPath("$.data.sections[0].id").value(secondarySection.toString()));
        }
    }

    /** Estructura: sin acceso al curso, el mismo 403 que por curso; roadmap inexistente, 404. */
    @Test
    void structureIsDeniedLikeTheCourseRoute() throws Exception {
        RequestPostProcessor notEnrolled = actingAs(Roles.STUDENT, outsider);

        read(API + "/courses/" + course, notEnrolled).andExpect(status().isForbidden());
        read(API + "/roadmaps/" + secondaryId, notEnrolled).andExpect(status().isForbidden());
        UUID missing = UUID.randomUUID();
        read(API + "/roadmaps/" + missing, actingAs(Roles.COURSE_PROFESSOR, professor))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("El roadmap " + missing + " no existe."));
    }

    /** A roadmap in another organization has the same 404 body as an absent row. */
    @Test
    void roadmapFromAnotherOrganizationIsIndistinguishableFromMissingRoadmap() throws Exception {
        UUID roadmapId = UUID.randomUUID();
        UUID organizationA = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
        UUID organizationB = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
        jdbc.update("INSERT INTO roadmap (id, course_cohort_id, archived, created_at, is_primary, name, "
                        + "organization_id) VALUES (?, ?, ?, ?, ?, ?, ?)",
                roadmapId, UUID.randomUUID(), false, Timestamp.from(Instant.now()), false,
                "Other organization", organizationB);

        String crossOrganization = read(API + "/roadmaps/" + roadmapId,
                actingAsInOrganization(Roles.COURSE_PROFESSOR, professor, organizationA))
                .andReturn().getResponse().getContentAsString();

        mvc.perform(get(API + "/roadmaps/" + roadmapId)
                        .with(actingAsInOrganization(Roles.ADMIN, professor, organizationA)))
                .andExpect(status().isNotFound());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(
                        API + "/roadmaps/" + roadmapId)
                        .with(actingAsInOrganization(Roles.ADMIN, professor, organizationA))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Changed\"}"))
                .andExpect(status().isNotFound());
        assertEquals("Other organization", jdbc.queryForObject(
                "SELECT name FROM roadmap WHERE id = ?", String.class, roadmapId));
        jdbc.update("DELETE FROM roadmap WHERE id = ?", roadmapId);
        String missing = read(API + "/roadmaps/" + roadmapId,
                actingAsInOrganization(Roles.COURSE_PROFESSOR, professor, organizationA))
                .andReturn().getResponse().getContentAsString();

        assertEquals(JsonPath.parse(missing).delete("$.timestamp").jsonString(),
                JsonPath.parse(crossOrganization).delete("$.timestamp").jsonString());
    }

    /** Staff from another organization sees a missing course across course routes and cannot write to it. */
    @Test
    void foreignCourseIsNotFoundAcrossCourseRoutesAndCannotCreateData() throws Exception {
        UUID organizationB = UUID.fromString("74835f35-da31-47a0-afff-607eea7e6ec1");
        UUID admin = UUID.randomUUID();
        UUID foreignCourse = UUID.randomUUID();
        when(ownership.isInOrganization(foreignCourse, organizationB)).thenReturn(false);
        RequestPostProcessor viewer = actingAsInOrganization(Roles.ADMIN, admin, organizationB);

        try {
            for (String path : new String[] {
                API + "/courses/" + foreignCourse + "/settings",
                API + "/courses/" + foreignCourse + "/roadmaps",
                API + "/courses/" + foreignCourse,
                API + "/courses/" + foreignCourse + "/graph",
                API + "/courses/" + foreignCourse + "/nodes/" + primaryNode,
                API + "/courses/" + foreignCourse + "/progress",
                API + "/courses/" + foreignCourse + "/students/" + student + "/progress",
                API + "/courses/" + foreignCourse + "/ranking",
                API + "/courses/" + foreignCourse + "/badges",
                API + "/courses/" + foreignCourse + "/students/" + student + "/badges"
            }) {
                mvc.perform(get(path).with(viewer))
                        .andExpect(status().isNotFound())
                        .andExpect(jsonPath("$.code").value("ROADMAP_NOT_FOUND"));
            }

            mvc.perform(put(API + "/courses/" + foreignCourse + "/settings").with(viewer)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"multiple_roadmaps_allowed\":true}"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("ROADMAP_NOT_FOUND"));
            mvc.perform(post(API + "/courses/" + foreignCourse + "/roadmaps").with(viewer)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Cross-org\"}"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("ROADMAP_NOT_FOUND"));

            assertEquals(0, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM roadmap WHERE course_cohort_id = ?", Integer.class, foreignCourse));
            assertEquals(0, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM course_settings WHERE course_cohort_id = ?", Integer.class, foreignCourse));
        } finally {
            jdbc.update("DELETE FROM course_settings WHERE course_cohort_id = ?", foreignCourse);
            jdbc.update("DELETE FROM roadmap WHERE course_cohort_id = ?", foreignCourse);
        }
    }

    /** Alta de sección: va al roadmap pedido, con el mismo control de dueño que por curso. */
    @Test
    void createSectionGoesToTheRequestedRoadmap() throws Exception {
        createSection(API + "/roadmaps/" + secondaryId + "/sections", actingAs(Roles.COURSE_PROFESSOR, professor))
                .andExpect(status().isCreated());

        read(API + "/roadmaps/" + secondaryId, actingAs(Roles.COURSE_PROFESSOR, professor))
                .andExpect(jsonPath("$.data.sections.length()").value(2));
        read(API + "/courses/" + course, actingAs(Roles.COURSE_PROFESSOR, professor))
                .andExpect(jsonPath("$.data.sections.length()").value(1));
    }

    /** Alta de sección: el profesor ajeno y el alumno reciben 403 en las dos rutas; inexistente, 404. */
    @Test
    void createSectionIsDeniedLikeTheCourseRoute() throws Exception {
        for (String path : new String[] {API + "/courses/" + course + "/sections",
            API + "/roadmaps/" + secondaryId + "/sections"}) {
            createSection(path, actingAs(Roles.COURSE_PROFESSOR, stranger)).andExpect(status().isForbidden());
            createSection(path, actingAs(Roles.STUDENT, student)).andExpect(status().isForbidden());
        }
        createSection(API + "/roadmaps/" + UUID.randomUUID() + "/sections",
                actingAs(Roles.COURSE_PROFESSOR, professor)).andExpect(status().isNotFound());
    }

    /** Detalle de nodo: principal igual que por curso; el segundo roadmap, su nodo. */
    @Test
    void nodeDetailByRoadmap() throws Exception {
        RequestPostProcessor viewer = actingAs(Roles.STUDENT, student);

        assertEquals(ok(API + "/courses/" + course + "/nodes/" + primaryNode, viewer),
                ok(API + "/roadmaps/" + primaryId + "/nodes/" + primaryNode, viewer));
        read(API + "/roadmaps/" + secondaryId + "/nodes/" + secondaryNode, viewer)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(secondaryNode.toString()))
                .andExpect(jsonPath("$.data.title").value("Lectura alternativa"));
    }

    /** Detalle de nodo: un nodo de otro roadmap (del mismo curso o de otro) es 404. */
    @Test
    void nodeOfAnotherRoadmapIsNotFound() throws Exception {
        RequestPostProcessor viewer = actingAs(Roles.STUDENT, student);

        read(API + "/roadmaps/" + primaryId + "/nodes/" + secondaryNode, viewer).andExpect(status().isNotFound());
        read(API + "/roadmaps/" + secondaryId + "/nodes/" + primaryNode, viewer).andExpect(status().isNotFound());
        read(API + "/roadmaps/" + secondaryId + "/nodes/" + foreignNode, viewer).andExpect(status().isNotFound());
        read(API + "/courses/" + course + "/nodes/" + foreignNode, viewer).andExpect(status().isForbidden());
    }

    /** Detalle de nodo: sin matrícula, 403 en las dos rutas; roadmap inexistente, 404. */
    @Test
    void nodeDetailIsDeniedLikeTheCourseRoute() throws Exception {
        RequestPostProcessor notEnrolled = actingAs(Roles.STUDENT, outsider);

        read(API + "/courses/" + course + "/nodes/" + primaryNode, notEnrolled).andExpect(status().isForbidden());
        read(API + "/roadmaps/" + secondaryId + "/nodes/" + secondaryNode, notEnrolled)
                .andExpect(status().isForbidden());
        read(API + "/roadmaps/" + UUID.randomUUID() + "/nodes/" + primaryNode, actingAs(Roles.STUDENT, student))
                .andExpect(status().isNotFound());
    }

    /** Material: principal igual que por curso; el segundo roadmap, solo el suyo. */
    @Test
    void materialsByRoadmap() throws Exception {
        RequestPostProcessor viewer = actingAs(Roles.STUDENT, student);

        assertEquals(ok(API + "/courses/" + course + "/materials", viewer),
                ok(API + "/roadmaps/" + primaryId + "/materials", viewer));
        read(API + "/roadmaps/" + secondaryId + "/materials", viewer)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.units.length()").value(1))
                .andExpect(jsonPath("$.data.units[0].section_id").value(secondarySection.toString()))
                .andExpect(jsonPath("$.data.units[0].materials[0].node_id").value(secondaryNode.toString()));
    }

    /** Material: sin matrícula, 403 en las dos rutas; profesor, 403 por rol; inexistente, 404. */
    @Test
    void materialsAreDeniedLikeTheCourseRoute() throws Exception {
        for (String path : new String[] {API + "/courses/" + course + "/materials",
            API + "/roadmaps/" + secondaryId + "/materials"}) {
            read(path, actingAs(Roles.STUDENT, outsider)).andExpect(status().isForbidden());
            read(path, actingAs(Roles.COURSE_PROFESSOR, professor)).andExpect(status().isForbidden());
        }
        read(API + "/roadmaps/" + UUID.randomUUID() + "/materials", actingAs(Roles.STUDENT, student))
                .andExpect(status().isNotFound());
    }

    /** Lectura: principal igual que por curso; el segundo roadmap, su unidad; ajena, 404. */
    @Test
    void readingProgressByRoadmap() throws Exception {
        RequestPostProcessor viewer = actingAs(Roles.STUDENT, student);

        Object byCourse = ok(API + "/courses/" + course + "/sections/" + primarySection + "/reading-progress",
                viewer);
        assertEquals(byCourse,
                ok(API + "/roadmaps/" + primaryId + "/sections/" + primarySection + "/reading-progress", viewer));
        read(API + "/roadmaps/" + primaryId + "/sections/" + primarySection + "/reading-progress", viewer)
                .andExpect(jsonPath("$.data.roadmap_id").value(primaryId.toString()));
        read(API + "/roadmaps/" + secondaryId + "/sections/" + secondarySection + "/reading-progress", viewer)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roadmap_id").value(secondaryId.toString()))
                .andExpect(jsonPath("$.data.section_id").value(secondarySection.toString()))
                .andExpect(jsonPath("$.data.mandatory_total").value(1));
        read(API + "/roadmaps/" + primaryId + "/sections/" + secondarySection + "/reading-progress", viewer)
                .andExpect(status().isNotFound());
        read(API + "/roadmaps/" + secondaryId + "/sections/" + foreignSection + "/reading-progress", viewer)
                .andExpect(status().isNotFound());
    }

    /** Lectura: sin matrícula, 403 en las dos rutas; roadmap inexistente, 404. */
    @Test
    void readingProgressIsDeniedLikeTheCourseRoute() throws Exception {
        RequestPostProcessor notEnrolled = actingAs(Roles.STUDENT, outsider);

        read(API + "/courses/" + course + "/sections/" + primarySection + "/reading-progress", notEnrolled)
                .andExpect(status().isForbidden());
        read(API + "/roadmaps/" + secondaryId + "/sections/" + secondarySection + "/reading-progress", notEnrolled)
                .andExpect(status().isForbidden());
        read(API + "/roadmaps/" + UUID.randomUUID() + "/sections/" + primarySection + "/reading-progress",
                actingAs(Roles.STUDENT, student)).andExpect(status().isNotFound());
    }

    /** Avance del alumno: principal igual que por curso; el segundo roadmap, sus nodos. */
    @Test
    void studentProgressByRoadmap() throws Exception {
        RequestPostProcessor viewer = actingAs(Roles.STUDENT, student);
        String suffix = "/students/" + student + "/progress";

        assertEquals(ok(API + "/courses/" + course + suffix, viewer), ok(API + "/roadmaps/" + primaryId + suffix,
                viewer));
        read(API + "/roadmaps/" + primaryId + suffix, viewer)
                .andExpect(jsonPath("$.data.roadmap_id").value(primaryId.toString()))
                .andExpect(jsonPath("$.data.nodes[?(@.node_id == '" + primaryNode + "')].node_id")
                        .value(primaryNode.toString()));
        read(API + "/roadmaps/" + secondaryId + suffix, viewer)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roadmap_id").value(secondaryId.toString()))
                .andExpect(jsonPath("$.data.course_id").value(course.toString()))
                .andExpect(jsonPath("$.data.nodes.length()").value(3))
                .andExpect(jsonPath("$.data.nodes[?(@.node_id == '" + secondaryNode + "')].node_id")
                        .value(secondaryNode.toString()));
    }

    /** Avance del alumno: otro alumno o uno sin matrícula, 403 en las dos rutas; inexistente, 404. */
    @Test
    void studentProgressIsDeniedLikeTheCourseRoute() throws Exception {
        for (String base : new String[] {API + "/courses/" + course, API + "/roadmaps/" + secondaryId}) {
            read(base + "/students/" + student + "/progress", actingAs(Roles.STUDENT, outsider))
                    .andExpect(status().isForbidden());
            read(base + "/students/" + outsider + "/progress", actingAs(Roles.STUDENT, outsider))
                    .andExpect(status().isForbidden());
        }
        read(API + "/roadmaps/" + UUID.randomUUID() + "/students/" + student + "/progress",
                actingAs(Roles.STUDENT, student)).andExpect(status().isNotFound());
    }

    /** Avance de la cohorte: principal igual que por curso; el segundo roadmap, el suyo. */
    @Test
    void cohortProgressByRoadmap() throws Exception {
        RequestPostProcessor owner = actingAs(Roles.COURSE_PROFESSOR, professor);

        assertEquals(ok(API + "/courses/" + course + "/progress", owner),
                ok(API + "/roadmaps/" + primaryId + "/progress", owner));
        read(API + "/roadmaps/" + secondaryId + "/progress", owner)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total_elements").value(1))
                .andExpect(jsonPath("$.data.content[0].roadmap_id").value(secondaryId.toString()))
                .andExpect(jsonPath("$.data.content[0].nodes[?(@.node_id == '" + secondaryNode + "')].node_id")
                        .value(secondaryNode.toString()));
        read(API + "/roadmaps/" + secondaryId + "/progress", actingAsService("MS,roadmap.progress.read"))
                .andExpect(status().isOk());
    }

    /** Avance de la cohorte: ajeno, alumno o servicio sin scope, 403 en las dos rutas; inexistente, 404. */
    @Test
    void cohortProgressIsDeniedLikeTheCourseRoute() throws Exception {
        for (String path : new String[] {API + "/courses/" + course + "/progress",
            API + "/roadmaps/" + secondaryId + "/progress"}) {
            read(path, actingAs(Roles.COURSE_PROFESSOR, stranger)).andExpect(status().isForbidden());
            read(path, actingAs(Roles.STUDENT, student)).andExpect(status().isForbidden());
            read(path, actingAsService("MS,challenges.catalog.read")).andExpect(status().isForbidden());
        }
        read(API + "/roadmaps/" + UUID.randomUUID() + "/progress", actingAs(Roles.COURSE_PROFESSOR, professor))
                .andExpect(status().isNotFound());
    }

    /**
     * Lectura obligatoria con material vinculado en la unidad dada.
     * @param sectionId unidad
     * @param name nombre visible
     * @return el id del nodo
     */
    private UUID linkedReading(UUID sectionId, String name) {
        UUID nodeId = graphService.createNode(sectionId, new NodeRequest(NodeType.CONTENT,name,1,null,true,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null)).id();
        NodeEntity node = nodes.findById(nodeId).orElseThrow();
        node.setContentId(UUID.randomUUID());
        node.setAvailable(true);
        nodes.save(node);
        return nodeId;
    }

    private ResultActions read(String path, RequestPostProcessor who) throws Exception {
        return mvc.perform(get(path).with(who));
    }

    /**
     * Cuerpo de una respuesta 200, sin el sobre (su timestamp cambia en cada pedido).
     * @param path ruta
     * @param who identidad del Gateway
     * @return el {@code data} de la respuesta
     * @throws Exception si falla el pedido
     */
    private Object ok(String path, RequestPostProcessor who) throws Exception {
        return JsonPath.read(read(path, who).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(), "$.data");
    }

    private ResultActions createSection(String path, RequestPostProcessor who) throws Exception {
        return mvc.perform(post(path).with(who).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Unidad nueva\",\"sort_order\":1}"));
    }

    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return request -> {
            request.addHeader("X-Principal-Type", "user");
            request.addHeader("X-User-Id", userId.toString());
            request.addHeader("X-User-Roles", role);
            request.addHeader("X-Organization-Id", TestOrganization.ID.toString());
            return request;
        };
    }

    private static RequestPostProcessor actingAsInOrganization(String role, UUID userId, UUID organizationId) {
        return request -> {
            actingAs(role, userId).postProcessRequest(request);
            request.removeHeader("X-Organization-Id");
            request.addHeader("X-Organization-Id", organizationId.toString());
            return request;
        };
    }

    private static RequestPostProcessor actingAsService(String scopes) {
        return request -> {
            request.addHeader("X-Principal-Type", "service");
            request.addHeader("X-Organization-Id", com.utn.tpi.roadmap.support.TestOrganization.ID.toString());
            request.addHeader("X-Service-Id", "backoffice-service");
            request.addHeader("X-Service-Scopes", scopes);
            return request;
        };
    }
}
