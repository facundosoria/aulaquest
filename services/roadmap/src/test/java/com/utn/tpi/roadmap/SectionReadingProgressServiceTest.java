package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.support.TestOrganization;
import com.jayway.jsonpath.JsonPath;
import com.utn.tpi.roadmap.common.security.Roles;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.SectionReadingProgress;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.SectionReadingProgressService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU-06, T-06.3: proyección {@code avance_lectura_unidad} que consume el gate.
 */
@SpringBootTest
class SectionReadingProgressServiceTest {

    private static final String API = "/api/roadmap";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private SectionReadingProgressService progress;

    @Autowired
    private StudentCourseRepository studentCourses;

    private MockMvc mvc;

    @MockitoBean
    private CohortOwnershipClient ownership;

    private final UUID course = UUID.randomUUID();

    private final UUID professor = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        lenient().when(ownership.isOwner(any(), any())).thenReturn(true);
    }

    @Test
    void sectionWithoutMandatoryContentIsCompleteByDefault() throws Exception {
        UUID sectionId = createSection("Intro", 1);
        create(API + "/sections/" + sectionId + "/nodes", contentNode(false));

        SectionReadingProgress result = progress.progressFor(sectionId, student);

        assertEquals(0, result.getMandatoryTotal());
        assertEquals(0, result.getReadCount());
        assertTrue(result.isComplete());
    }

    @Test
    void countsOnlyMandatoryContentAndUpdatesAsTheStudentReads() throws Exception {
        UUID sectionId = createSection("Intro", 1);
        String mandatory1 = create(API + "/sections/" + sectionId + "/nodes", contentNode(true));
        String mandatory2 = create(API + "/sections/" + sectionId + "/nodes", contentNode(true));
        create(API + "/sections/" + sectionId + "/nodes", contentNode(false));
        enroll();

        SectionReadingProgress beforeReading = progress.progressFor(sectionId, student);
        assertEquals(2, beforeReading.getMandatoryTotal());
        assertEquals(0, beforeReading.getReadCount());
        assertFalse(beforeReading.isComplete());

        readContent(mandatory1);
        SectionReadingProgress afterOne = progress.progressFor(sectionId, student);
        assertEquals(1, afterOne.getReadCount());
        assertFalse(afterOne.isComplete());

        readContent(mandatory2);
        SectionReadingProgress afterBoth = progress.progressFor(sectionId, student);
        assertEquals(2, afterBoth.getReadCount());
        assertTrue(afterBoth.isComplete());
    }

    @Test
    void endpointReturnsOneOfFourAfterReadingOneMandatoryContent() throws Exception {
        UUID sectionId = createSection("Intro", 1);
        String mandatory1 = create(API + "/sections/" + sectionId + "/nodes", contentNode(true));
        create(API + "/sections/" + sectionId + "/nodes", contentNode(true));
        create(API + "/sections/" + sectionId + "/nodes", contentNode(true));
        create(API + "/sections/" + sectionId + "/nodes", contentNode(true));
        enroll();
        readContent(mandatory1);

        mvc.perform(get(API + "/courses/" + course + "/sections/" + sectionId + "/reading-progress")
                        .with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.section_id").value(sectionId.toString()))
                .andExpect(jsonPath("$.data.mandatory_total").value(4))
                .andExpect(jsonPath("$.data.read_count").value(1))
                .andExpect(jsonPath("$.data.complete").value(false));
    }

    @Test
    void endpointReflectsANewReadingWithoutAnyCaching() throws Exception {
        UUID sectionId = createSection("Intro", 1);
        String mandatory1 = create(API + "/sections/" + sectionId + "/nodes", contentNode(true));
        String mandatory2 = create(API + "/sections/" + sectionId + "/nodes", contentNode(true));
        enroll();
        readContent(mandatory1);
        mvc.perform(get(API + "/courses/" + course + "/sections/" + sectionId + "/reading-progress")
                        .with(actingAs(Roles.STUDENT, student)))
                .andExpect(jsonPath("$.data.read_count").value(1));

        readContent(mandatory2);

        mvc.perform(get(API + "/courses/" + course + "/sections/" + sectionId + "/reading-progress")
                        .with(actingAs(Roles.STUDENT, student)))
                .andExpect(jsonPath("$.data.read_count").value(2))
                .andExpect(jsonPath("$.data.complete").value(true));
    }

    @Test
    void endpointReportsNoMandatoryReadingsForASectionWithout() throws Exception {
        UUID sectionId = createSection("Intro", 1);
        enroll();

        mvc.perform(get(API + "/courses/" + course + "/sections/" + sectionId + "/reading-progress")
                        .with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mandatory_total").value(0))
                .andExpect(jsonPath("$.data.read_count").value(0))
                .andExpect(jsonPath("$.data.complete").value(true));
    }

    @Test
    void endpointRejectsAStudentNotEnrolledInTheCourse() throws Exception {
        UUID sectionId = createSection("Intro", 1);

        mvc.perform(get(API + "/courses/" + course + "/sections/" + sectionId + "/reading-progress")
                        .with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isForbidden());
    }

    @Test
    void endpointRejectsASectionThatBelongsToAnotherCourse() throws Exception {
        UUID sectionId = createSection("Intro", 1);
        enroll();
        UUID otherCourse = UUID.randomUUID();

        mvc.perform(get(API + "/courses/" + otherCourse + "/sections/" + sectionId + "/reading-progress")
                        .with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isNotFound());
    }

    @Test
    void endpointIsNotAvailableToAProfessor() throws Exception {
        UUID sectionId = createSection("Intro", 1);

        mvc.perform(get(API + "/courses/" + course + "/sections/" + sectionId + "/reading-progress")
                        .with(actingAs(Roles.COURSE_PROFESSOR, professor)))
                .andExpect(status().isForbidden());
    }

    private void enroll() {
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(course);
        state.setStudentId(student);
        state.setActive(true);
        studentCourses.save(state);
    }

    private void readContent(String nodeId) throws Exception {
        mvc.perform(post(API + "/nodes/" + nodeId + "/read").with(actingAs(Roles.STUDENT, student)))
                .andExpect(status().isOk());
    }

    private UUID createSection(String name, int sortOrder) throws Exception {
        return UUID.fromString(create(API + "/courses/" + course + "/sections",
                "{\"name\":\"" + name + "\",\"sort_order\":" + sortOrder + "}"));
    }

    private String create(String url, String json) throws Exception {
        String body = mvc.perform(post(url).with(actingAs(Roles.COURSE_PROFESSOR, professor))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private static String contentNode(boolean mandatory) {
        return "{\"type\":\"CONTENT\",\"name\":\"Reading-" + UUID.randomUUID()
                + "\",\"sort_order\":1,\"mandatory\":" + mandatory + ",\"lives_policy\":\"STANDARD\","
                + "\"resource_url\":\"https://example.com/guia\",\"resource_type\":\"pdf\"}";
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
