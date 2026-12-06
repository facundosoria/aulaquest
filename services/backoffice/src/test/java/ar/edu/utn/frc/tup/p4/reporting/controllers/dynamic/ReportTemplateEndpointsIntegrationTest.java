package ar.edu.utn.frc.tup.p4.reporting.controllers.dynamic;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import ar.edu.utn.frc.tup.p4.reporting.entities.ReportTemplate;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ReportTemplateRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TeacherMembershipPort;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The saved templates end to end, with the real filter, security, scope
 * resolver, service and repository (H2). Only the T02 membership is a mock.
 * It proves what no unit test can: that a template is private to its owner
 * (the ADMIN included), that a PROFESSOR only saves on a course they teach,
 * and that the allow-list is enforced before anything is stored.
 */
@Tag("integration")
@SpringBootTest
class ReportTemplateEndpointsIntegrationTest {

    private static final String TEMPLATES_URL = "/api/backoffice/reports/templates";

    private static final String PROFESSOR_ONE = "f96f4ed8-b8e5-5dad-a1f5-c2009b0a86d4";

    private static final String PROFESSOR_TWO = "4e635978-2beb-50da-afd7-f78735ed68b7";

    private static final UUID ORGANIZATION_ID = TestOrganizations.ORGANIZATION_ID;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private ReportTemplateRepository reportTemplateRepository;

    @Autowired
    private CourseOrganizationRepository courseOrganizationRepository;

    /** T02 membership: a mock answers false (fail-closed) unless a test says otherwise. */
    @MockitoBean
    private TeacherMembershipPort teacherMembershipPort;

    /** The real tenant context, watched to prove the scope reaches the transaction. */
    @MockitoSpyBean
    private TenantContext tenantContext;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        reportTemplateRepository.deleteAll();
        courseOrganizationRepository.deleteAll();
        registerCourse("C-1");
        registerCourse("C-9");
        when(teacherMembershipPort.isMember("C-1", PROFESSOR_ONE, ORGANIZATION_ID.toString())).thenReturn(true);
        when(teacherMembershipPort.isMember("C-1", PROFESSOR_TWO, ORGANIZATION_ID.toString())).thenReturn(true);
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String userId, String role) {
        return request
                .header("X-Principal-Type", "user")
                .header("X-User-Id", userId)
                .header("X-User-Roles", role)
                .header(OrganizationContext.ORGANIZATION_HEADER, ORGANIZATION_ID.toString())
                .accept(MediaType.APPLICATION_JSON);
    }

    private void registerCourse(String courseId) {
        CourseOrganization courseOrganization = new CourseOrganization();
        courseOrganization.setCourseId(courseId);
        courseOrganization.setOrganizationId(ORGANIZATION_ID);
        courseOrganizationRepository.save(courseOrganization);
    }

    private static String body(String name, String course) {
        String courseJson = course == null ? "null" : "\"" + course + "\"";
        return "{\"name\": \"" + name + "\", \"course_id\": " + courseJson + ", \"config\": {\"course_id\": " + courseJson
                + ", \"metrics\": [\"APPROVAL_RATE\", \"ACTIVE_STUDENTS\"], \"group_by\": [\"WEEK\"], "
                + "\"from\": \"2026-09-01\", \"to\": \"2026-09-30\"}}";
    }

    private long createAs(String userId, String role, String name, String course) throws Exception {
        MvcResult result = mockMvc.perform(as(post(TEMPLATES_URL), userId, role)
                        .contentType(MediaType.APPLICATION_JSON).content(body(name, course)))
                .andExpect(status().isCreated()).andReturn();
        String location = result.getResponse().getHeader("Location");
        return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
    }

    // -------------------------------------------------------------- create

    @Test
    @DisplayName("A PROFESSOR saves a template on their course and it is stored with them as the owner")
    void create_professorOnOwnCourse_returns201AndStoresItForThem() throws Exception {
        // GIVEN: the professor teaches C-1

        // WHEN
        ResultActions result = mockMvc.perform(as(post(TEMPLATES_URL), PROFESSOR_ONE, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content(body("Weekly approval", "C-1")));

        // THEN
        result.andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/reports/templates/" + latestId())))
                .andExpect(jsonPath("$.name").value("Weekly approval"))
                .andExpect(jsonPath("$.course_id").value("C-1"))
                .andExpect(jsonPath("$.favorite").value(false))
                .andExpect(jsonPath("$.config.metrics[0]").value("APPROVAL_RATE"))
                .andExpect(jsonPath("$.config.from").value("2026-09-01"));
        List<ReportTemplate> stored = reportTemplateRepository.findAll();
        assertEquals(1, stored.size());
        assertEquals(PROFESSOR_ONE, stored.get(0).getOwnerId());
        verify(tenantContext).apply(ReportScope.forCourse("C-1", ORGANIZATION_ID));
    }

    private long latestId() {
        return reportTemplateRepository.findAll().stream().mapToLong(ReportTemplate::getId).max().orElse(-1L);
    }

    @Test
    @DisplayName("A PROFESSOR who does not teach the course gets 403 and nothing is stored")
    void create_professorNotMember_returns403AndStoresNothing() throws Exception {
        // GIVEN: T02 does not confirm the membership of C-9

        // WHEN
        ResultActions result = mockMvc.perform(as(post(TEMPLATES_URL), PROFESSOR_ONE, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content(body("Foreign", "C-9")));

        // THEN
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
        assertEquals(0, reportTemplateRepository.count());
        verify(tenantContext, never()).apply(any());
    }

    @Test
    @DisplayName("A PROFESSOR cannot save a template of the platform")
    void create_professorPlatformTemplate_returns403() throws Exception {
        // GIVEN: a template with no course

        // WHEN
        ResultActions result = mockMvc.perform(as(post(TEMPLATES_URL), PROFESSOR_ONE, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content(body("Platform", null)));

        // THEN
        result.andExpect(status().isForbidden());
        assertEquals(0, reportTemplateRepository.count());
    }

    @Test
    @DisplayName("A PROFESSOR cannot save a template for a course named ALL")
    void create_courseNamedAll_returns403() throws Exception {
        // GIVEN: T02 would even confirm the membership
        when(teacherMembershipPort.isMember("ALL", PROFESSOR_ONE, ORGANIZATION_ID.toString())).thenReturn(true);

        // WHEN
        ResultActions result = mockMvc.perform(as(post(TEMPLATES_URL), PROFESSOR_ONE, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content(body("Marker", "ALL")));

        // THEN
        result.andExpect(status().isForbidden());
        assertEquals(0, reportTemplateRepository.count());
    }

    @Test
    @DisplayName("An organization ADMIN saves an organization-wide template")
    void create_adminOrganizationTemplate_returns201WithTheOrganizationScope() throws Exception {
        // GIVEN: a template without a course that remains owned by the organization

        // WHEN
        ResultActions result = mockMvc.perform(as(post(TEMPLATES_URL), "442da631-f6df-59f7-b992-1caa785d632e", "ADMIN")
                .contentType(MediaType.APPLICATION_JSON).content(body("Platform", null)));

        // THEN
        result.andExpect(status().isCreated()).andExpect(jsonPath("$.course_id").value(nullValue()));
        verify(tenantContext).apply(ReportScope.forOrganization(ORGANIZATION_ID));
    }

    @Test
    @DisplayName("A metric outside the allow-list answers 400 and nothing is stored")
    void create_unknownMetric_returns400AndStoresNothing() throws Exception {
        // GIVEN: a metric that is not in the closed list
        String unknown = "{\"name\": \"Bad\", \"course_id\": \"C-1\", \"config\": {\"metrics\": [\"DROP_TABLE\"]}}";

        // WHEN
        ResultActions result = mockMvc.perform(as(post(TEMPLATES_URL), PROFESSOR_ONE, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content(unknown));

        // THEN
        result.andExpect(status().isBadRequest());
        assertEquals(0, reportTemplateRepository.count());
    }

    @Test
    @DisplayName("There is no teacher dimension to group by: it answers 400")
    void create_groupByTeacher_returns400() throws Exception {
        // GIVEN: the dimension that would compare teachers
        String byTeacher = "{\"name\": \"Bad\", \"course_id\": \"C-1\", "
                + "\"config\": {\"metrics\": [\"APPROVAL_RATE\"], \"group_by\": [\"TEACHER\"]}}";

        // WHEN
        ResultActions result = mockMvc.perform(as(post(TEMPLATES_URL), PROFESSOR_ONE, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content(byTeacher));

        // THEN
        result.andExpect(status().isBadRequest());
        assertEquals(0, reportTemplateRepository.count());
    }

    @Test
    @DisplayName("A STUDENT never reaches the templates")
    void create_student_returns403() throws Exception {
        // GIVEN: any body

        // WHEN
        ResultActions result = mockMvc.perform(as(post(TEMPLATES_URL), "6f002de8-2f68-5c7e-9027-b9aee9a547ac", "STUDENT")
                .contentType(MediaType.APPLICATION_JSON).content(body("Nope", "C-1")));

        // THEN
        result.andExpect(status().isForbidden());
        assertEquals(0, reportTemplateRepository.count());
    }

    @Test
    @DisplayName("An anonymous caller is rejected with 401")
    void list_anonymous_returns401() throws Exception {
        // GIVEN: a request without principal headers

        // WHEN
        ResultActions result = mockMvc.perform(get(TEMPLATES_URL).accept(MediaType.APPLICATION_JSON));

        // THEN
        result.andExpect(status().isUnauthorized());
    }

    // ---------------------------------------------------------------- list

    @Test
    @DisplayName("The list has only the templates of the caller, favorites first")
    void list_twoProfessors_returnsOnlyTheCallersTemplatesFavoritesFirst() throws Exception {
        // GIVEN: professor one has two templates and professor two has one
        createAs(PROFESSOR_ONE, "PROFESSOR", "Zeta", "C-1");
        long favoriteId = createAs(PROFESSOR_ONE, "PROFESSOR", "Alfa", "C-1");
        createAs(PROFESSOR_TWO, "PROFESSOR", "Ajena", "C-1");
        mockMvc.perform(as(patch(TEMPLATES_URL + "/" + favoriteId + "/favorite"), PROFESSOR_ONE, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content("{\"favorite\": true}"))
                .andExpect(status().isOk());

        // WHEN
        ResultActions result = mockMvc.perform(as(get(TEMPLATES_URL), PROFESSOR_ONE, "PROFESSOR"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].name").value("Alfa"))
                .andExpect(jsonPath("$[0].favorite").value(true))
                .andExpect(jsonPath("$[1].name").value("Zeta"));
    }

    @Test
    @DisplayName("Even an ADMIN sees only their own templates, never the ones of a professor")
    void list_admin_doesNotSeeTheTemplatesOfAProfessor() throws Exception {
        // GIVEN: a professor's template
        createAs(PROFESSOR_ONE, "PROFESSOR", "Private", "C-1");

        // WHEN
        ResultActions result = mockMvc.perform(as(get(TEMPLATES_URL), "442da631-f6df-59f7-b992-1caa785d632e", "ADMIN"));

        // THEN
        result.andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("A template with a metric that left the catalog does not break the list of the caller")
    void list_templateWithARetiredMetric_isLeftOutAndTheRestIsListed() throws Exception {
        // GIVEN: two saved templates, and the first one later names a metric that was retired
        long retiredId = createAs(PROFESSOR_ONE, "PROFESSOR", "Old", "C-1");
        createAs(PROFESSOR_ONE, "PROFESSOR", "Current", "C-1");
        ReportTemplate retired = reportTemplateRepository.findById(retiredId).orElseThrow();
        ObjectNode definition = retired.getConfig().deepCopy();
        ((ArrayNode) definition.get("metrics")).add("RETIRED_METRIC");
        retired.setConfig(definition);
        reportTemplateRepository.save(retired);

        // WHEN
        ResultActions result = mockMvc.perform(as(get(TEMPLATES_URL), PROFESSOR_ONE, "PROFESSOR"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Current"));
    }

    // ---------------------------------------------- templates of someone else

    @Test
    @DisplayName("Another professor cannot update, mark or delete a template: it answers 404 and nothing changes")
    void modify_templateOfAnotherProfessor_returns404AndChangesNothing() throws Exception {
        // GIVEN
        long id = createAs(PROFESSOR_ONE, "PROFESSOR", "Mine", "C-1");

        // WHEN
        ResultActions update = mockMvc.perform(as(put(TEMPLATES_URL + "/" + id), PROFESSOR_TWO, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content(body("Hijacked", "C-1")));
        ResultActions favorite = mockMvc.perform(as(patch(TEMPLATES_URL + "/" + id + "/favorite"), PROFESSOR_TWO,
                "PROFESSOR").contentType(MediaType.APPLICATION_JSON).content("{\"favorite\": true}"));
        ResultActions deletion = mockMvc.perform(as(delete(TEMPLATES_URL + "/" + id), PROFESSOR_TWO, "PROFESSOR"));

        // THEN
        update.andExpect(status().isNotFound());
        favorite.andExpect(status().isNotFound());
        deletion.andExpect(status().isNotFound());
        ReportTemplate untouched = reportTemplateRepository.findById(id).orElseThrow();
        assertEquals("Mine", untouched.getName());
        assertEquals(PROFESSOR_ONE, untouched.getOwnerId());
        assertFalse(untouched.isFavorite());
    }

    @Test
    @DisplayName("An ADMIN cannot modify the template of a professor either")
    void modify_templateOfAProfessorAsAdmin_returns404() throws Exception {
        // GIVEN
        long id = createAs(PROFESSOR_ONE, "PROFESSOR", "Mine", "C-1");

        // WHEN
        ResultActions deletion = mockMvc.perform(as(delete(TEMPLATES_URL + "/" + id), "442da631-f6df-59f7-b992-1caa785d632e", "ADMIN"));

        // THEN
        deletion.andExpect(status().isNotFound());
        assertTrue(reportTemplateRepository.findById(id).isPresent());
    }

    @Test
    @DisplayName("A template that does not exist answers 404 as well")
    void modify_nonExistingTemplate_returns404() throws Exception {
        // GIVEN: an id nobody has

        // WHEN
        ResultActions result = mockMvc.perform(as(delete(TEMPLATES_URL + "/987654"), PROFESSOR_ONE, "PROFESSOR"));

        // THEN
        result.andExpect(status().isNotFound());
    }

    // ------------------------------------------------- own template changes

    @Test
    @DisplayName("The owner replaces their template and the stored definition changes")
    void update_ownTemplate_replacesTheDefinition() throws Exception {
        // GIVEN
        long id = createAs(PROFESSOR_ONE, "PROFESSOR", "Old name", "C-1");
        String replacement = "{\"name\": \"New name\", \"course_id\": \"C-1\", "
                + "\"config\": {\"metrics\": [\"FAILURE_RATE\"], \"group_by\": [\"RISK_LEVEL\"]}}";

        // WHEN
        ResultActions result = mockMvc.perform(as(put(TEMPLATES_URL + "/" + id), PROFESSOR_ONE, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content(replacement));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.name").value("New name"))
                .andExpect(jsonPath("$.config.metrics[0]").value("FAILURE_RATE"))
                .andExpect(jsonPath("$.config.group_by[0]").value("RISK_LEVEL"));
        ReportTemplate stored = reportTemplateRepository.findById(id).orElseThrow();
        assertEquals("FAILURE_RATE", stored.getConfig().get("metrics").get(0).asText());
        assertEquals(PROFESSOR_ONE, stored.getOwnerId());
    }

    @Test
    @DisplayName("Moving an own template to a course the professor does not teach is denied")
    void update_toAForeignCourse_returns403AndKeepsTheTemplate() throws Exception {
        // GIVEN
        long id = createAs(PROFESSOR_ONE, "PROFESSOR", "Mine", "C-1");

        // WHEN
        ResultActions result = mockMvc.perform(as(put(TEMPLATES_URL + "/" + id), PROFESSOR_ONE, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content(body("Mine", "C-9")));

        // THEN
        result.andExpect(status().isForbidden());
        assertEquals("C-1", reportTemplateRepository.findById(id).orElseThrow().getCourseId());
    }

    @Test
    @DisplayName("The owner can delete a template of a course they no longer teach")
    void delete_ownTemplateAfterLosingTheCourse_returns204() throws Exception {
        // GIVEN: the template was saved while the professor taught C-1, and then T02 stops confirming it
        long id = createAs(PROFESSOR_ONE, "PROFESSOR", "Old", "C-1");
        when(teacherMembershipPort.isMember("C-1", PROFESSOR_ONE, ORGANIZATION_ID.toString())).thenReturn(false);

        // WHEN
        ResultActions result = mockMvc.perform(as(delete(TEMPLATES_URL + "/" + id), PROFESSOR_ONE, "PROFESSOR"));

        // THEN
        result.andExpect(status().isNoContent());
        assertEquals(0, reportTemplateRepository.count());
    }

    @Test
    @DisplayName("Unmarking a favorite puts the template back by name")
    void setFavorite_toggledOff_returnsTheTemplateToNameOrder() throws Exception {
        // GIVEN: a favorite and a plain template
        long first = createAs(PROFESSOR_ONE, "PROFESSOR", "Zeta", "C-1");
        createAs(PROFESSOR_ONE, "PROFESSOR", "Alfa", "C-1");
        mockMvc.perform(as(patch(TEMPLATES_URL + "/" + first + "/favorite"), PROFESSOR_ONE, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content("{\"favorite\": true}")).andExpect(status().isOk());

        // WHEN
        mockMvc.perform(as(patch(TEMPLATES_URL + "/" + first + "/favorite"), PROFESSOR_ONE, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content("{\"favorite\": false}")).andExpect(status().isOk());
        ResultActions result = mockMvc.perform(as(get(TEMPLATES_URL), PROFESSOR_ONE, "PROFESSOR"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Alfa"))
                .andExpect(jsonPath("$[1].name").value("Zeta"));
    }
}
