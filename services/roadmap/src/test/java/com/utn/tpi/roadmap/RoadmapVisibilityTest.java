package com.utn.tpi.roadmap;

import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseGroup;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseGroupsClient;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-61.2 (HU-61): el alumno ve solo los roadmaps de sus comisiones o los
 * marcados para todos, y entrar por URL a uno de otra comisión es 403. Stack
 * HTTP real con {@code roadmap-by-group} encendido; las comisiones salen del
 * doble en memoria de Courses.
 */
@SpringBootTest
class RoadmapVisibilityTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private com.utn.tpi.roadmap.repositories.RoadmapRepository roadmapRepository;

    /** Doble de comisiones publicado por {@code StubClientsConfiguration} (mode=stub). */
    @Autowired
    private CourseGroupsClient courseGroupsClient;

    private InMemoryCourseGroupsClient courseGroups;

    @MockitoBean
    private CohortOwnershipClient ownership;

    private MockMvc mvc;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private final CourseGroup group2w1 = new CourseGroup(UUID.randomUUID(), "2W1");

    private final CourseGroup group2w2 = new CourseGroup(UUID.randomUUID(), "2W2");

    private UUID theory;

    private UUID practiceOf2w1;

    private UUID practiceOf2w2;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        courseGroups = (InMemoryCourseGroupsClient) courseGroupsClient;
        courseGroups.reset();
        courseGroups.addGroup(course, group2w2);
        courseGroups.assign(course, student, group2w1);
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
        RoadmapTestSupport.allowTestOrganization(ownership);
        enroll();

        theory = created("Teórico");
        send(put(API + "/courses/" + course + "/settings").contentType(MediaType.APPLICATION_JSON)
                .content("{\"multiple_roadmaps_allowed\":true}"), owner()).andExpect(status().isOk());
        practiceOf2w1 = created("Práctico 2W1");
        practiceOf2w2 = created("Práctico 2W2");
        assignTo(practiceOf2w1, group2w1);
        assignTo(practiceOf2w2, group2w2);
    }

    /** Ve el de todos y el de su comisión; el de la otra comisión no aparece. */
    @Test
    void theStudentListsTheRoadmapsForEveryoneAndForHisGroup() throws Exception {
        send(get(API + "/courses/" + course + "/roadmaps"), asStudent())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].roadmap_id").value(contains(theory.toString(), practiceOf2w1.toString())));
    }

    /** El profesor sigue viendo todos los roadmaps del curso. */
    @Test
    void theOwnerStillListsEveryRoadmap() throws Exception {
        send(get(API + "/courses/" + course + "/roadmaps"), owner())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3));
    }

    /** Entra por URL a los que ve; al de otra comisión, 403 roadmap.not-visible. */
    @Test
    void enteringTheRoadmapOfAnotherGroupByUrlIsForbidden() throws Exception {
        send(get(API + "/roadmaps/" + practiceOf2w1), asStudent()).andExpect(status().isOk());
        send(get(API + "/roadmaps/" + theory), asStudent()).andExpect(status().isOk());

        send(get(API + "/roadmaps/" + practiceOf2w2), asStudent())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Este roadmap no está habilitado para tu comisión."));
    }

    /** El staff entra a cualquier roadmap del curso, sea de la comisión que sea. */
    @Test
    void theStaffEntersTheRoadmapOfAnyGroup() throws Exception {
        send(get(API + "/roadmaps/" + practiceOf2w2), owner()).andExpect(status().isOk());
        send(get(API + "/roadmaps/" + practiceOf2w2), actingAs(Roles.ADMIN, UUID.randomUUID()))
                .andExpect(status().isOk());
    }

    /** Si Courses no responde no se muestra de más: 503 en la lista y al entrar por URL. */
    @Test
    void withCoursesDownTheStudentGetsServiceUnavailable() throws Exception {
        courseGroups.setUnavailable(true);

        send(get(API + "/courses/" + course + "/roadmaps"), asStudent()).andExpect(status().isServiceUnavailable());
        send(get(API + "/roadmaps/" + practiceOf2w2), asStudent()).andExpect(status().isServiceUnavailable());
    }

    /** Un alumno sin matrícula no lista los roadmaps del curso. */
    @Test
    void aStudentWhoIsNotEnrolledCannotListTheRoadmaps() throws Exception {
        send(get(API + "/courses/" + course + "/roadmaps"), actingAs(Roles.STUDENT, UUID.randomUUID()))
                .andExpect(status().isForbidden());
    }

    /** Oculto: el alumno no lo lista ni entra (404); el staff lo sigue viendo; mostrarlo lo devuelve. */
    @Test
    void aHiddenRoadmapIsInvisibleToTheStudentOnly() throws Exception {
        hide(practiceOf2w1, true).andExpect(status().isOk()).andExpect(jsonPath("$.data.is_hidden").value(true));

        send(get(API + "/courses/" + course + "/roadmaps"), asStudent())
                .andExpect(jsonPath("$.data[*].roadmap_id").value(contains(theory.toString())));
        send(get(API + "/roadmaps/" + practiceOf2w1), asStudent()).andExpect(status().isNotFound());
        send(get(API + "/roadmaps/" + practiceOf2w1), owner()).andExpect(status().isOk());
        send(get(API + "/courses/" + course + "/roadmaps"), owner())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[?(@.roadmap_id=='" + practiceOf2w1 + "')].is_hidden").value(true));

        hide(practiceOf2w1, false).andExpect(status().isOk()).andExpect(jsonPath("$.data.is_hidden").value(false));
        send(get(API + "/roadmaps/" + practiceOf2w1), asStudent()).andExpect(status().isOk());
    }

    /** El principal no se oculta: 409 roadmap.primary-hidden. */
    @Test
    void thePrimaryRoadmapCannotBeHidden() throws Exception {
        hide(theory, true).andExpect(status().isConflict());
    }

    /** Un roadmap oculto no puede convertirse en principal: 409 roadmap.primary-hidden. */
    @Test
    void aHiddenRoadmapCannotBeMadePrimary() throws Exception {
        hide(practiceOf2w1, true).andExpect(status().isOk());
        send(patch(API + "/roadmaps/" + practiceOf2w1).contentType(MediaType.APPLICATION_JSON)
                .content("{\"is_primary\":true}"), owner()).andExpect(status().isConflict());
    }

    /** Curso archivado: ocultar es 409 course.archived. */
    @Test
    void hidingInAnArchivedCourseIsConflict() throws Exception {
        for (var roadmap : roadmapRepository.findAllByCourseCohortId(course)) {
            roadmap.setArchived(true);
            roadmapRepository.saveAndFlush(roadmap);
        }
        hide(practiceOf2w1, true).andExpect(status().isConflict());
    }

    private ResultActions hide(UUID roadmap, boolean hidden) throws Exception {
        return send(patch(API + "/roadmaps/" + roadmap).contentType(MediaType.APPLICATION_JSON)
                .content("{\"is_hidden\":" + hidden + "}"), owner());
    }

    private void enroll() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(true);
        state.setLives(3);
        studentCourses.save(state);
    }

    private UUID created(String name) throws Exception {
        String body = send(post(API + "/courses/" + course + "/roadmaps").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\"}"), owner())
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.data.roadmap_id"));
    }

    private void assignTo(UUID roadmap, CourseGroup group) throws Exception {
        send(put(API + "/roadmaps/" + roadmap + "/groups").contentType(MediaType.APPLICATION_JSON)
                .content("{\"all\":false,\"group_ids\":[\"" + group.id() + "\"]}"), owner())
                .andExpect(status().isOk());
    }

    private ResultActions send(MockHttpServletRequestBuilder request, RequestPostProcessor actor) throws Exception {
        return mvc.perform(request.with(actor));
    }

    private RequestPostProcessor owner() {
        return actingAs(Roles.COURSE_PROFESSOR, professor);
    }

    private RequestPostProcessor asStudent() {
        return actingAs(Roles.STUDENT, student);
    }

    private static RequestPostProcessor actingAs(String role, UUID userId) {
        return RoadmapTestSupport.actingAs(role, userId);
    }
}
