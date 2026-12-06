package ar.edu.utn.frc.tup.p4.reporting.controllers.kpi;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyDimension;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveySummary;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.SurveySummaryRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TeacherMembershipPort;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The CSAT KPI endpoints end to end, with the real filter, security, scope
 * resolver, service, query and repository (H2). Only the T02 membership is a
 * mock, as in the teacher panel test: it answers false (fail-closed) unless a
 * test says otherwise. It proves what no unit test can: that a PROFESSOR only
 * reads a course they teach, that the scope reaches the transaction, that the
 * platform is reserved to the ADMIN, and that hidden values never reach the
 * response body. H2 has no RLS: the policy itself is covered by
 * SurveySummaryRlsIntegrationTest on PostgreSQL. PAR-18 is not seeded on H2,
 * so the default minimum of 5 applies.
 */
@Tag("integration")
@SpringBootTest
class CsatKpiEndpointsIntegrationTest {

    private static final String COURSE_URL = "/api/backoffice/reports/courses/{courseId}/kpis";

    private static final String PLATFORM_URL = "/api/backoffice/reports/platform";

    private static final String PLATFORM_COURSES_URL = "/api/backoffice/reports/platform/courses/query";

    private static final String PROFESSOR_ID = UUID.nameUUIDFromBytes(
            "usr-professor".getBytes(StandardCharsets.UTF_8)).toString();

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private SurveySummaryRepository surveySummaryRepository;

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
        surveySummaryRepository.deleteAll();
        courseOrganizationRepository.deleteAll();
        registerCourse("C-1");
        registerCourse("C-9");
    }

    private static MockHttpServletRequestBuilder asRole(MockHttpServletRequestBuilder request, String role) {
        return request
                .header("X-Principal-Type", "user")
                .header("X-User-Id", UUID.nameUUIDFromBytes(("usr-" + role.toLowerCase())
                        .getBytes(StandardCharsets.UTF_8)).toString())
                .header("X-User-Roles", role)
                .header(OrganizationContext.ORGANIZATION_HEADER,
                        TestOrganizations.ORGANIZATION_ID.toString())
                .accept(MediaType.APPLICATION_JSON);
    }

    private static MockHttpServletRequestBuilder asPlatformRole(MockHttpServletRequestBuilder request, String role) {
        return request.header("X-Principal-Type", "user")
                .header("X-User-Id", UUID.nameUUIDFromBytes(("usr-" + role.toLowerCase())
                        .getBytes(StandardCharsets.UTF_8)).toString())
                .header("X-User-Roles", role)
                .accept(MediaType.APPLICATION_JSON);
    }

    private void registerCourse(String courseId) {
        CourseOrganization course = new CourseOrganization();
        course.setCourseId(courseId);
        course.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        courseOrganizationRepository.save(course);
    }

    private void givenSurvey(String courseId, int fourStars, int fiveStars, int abstentions, boolean closed) {
        surveySummaryRepository.save(new SurveySummary(courseId, SurveyDimension.COURSE, TestOrganizations.ORGANIZATION_ID,
                0, 0, 0, fourStars, fiveStars, abstentions, closed, null, null));
    }

    @Test
    @DisplayName("An ADMIN sees the values of a closed survey with enough answers")
    void getCourseKpis_adminClosedSurvey_returnsTheValues() throws Exception {
        // GIVEN: 10 answers, all satisfied, and 3 abstentions
        givenSurvey("C-1", 5, 5, 3, true);

        // WHEN
        final ResultActions result = mockMvc.perform(asRole(get(COURSE_URL, "C-1"), "ADMIN"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value("C-1"))
                .andExpect(jsonPath("$.responses").value(10))
                .andExpect(jsonPath("$.abstentions").value(3))
                .andExpect(jsonPath("$.distribution['4']").value(5))
                .andExpect(jsonPath("$.satisfied_pct").value(100.0))
                .andExpect(jsonPath("$.insufficient_sample").value(false))
                .andExpect(jsonPath("$.available_after_course_close").value(false))
                .andExpect(jsonPath("$.freshness.threshold_minutes").value(15));
    }

    @Test
    @DisplayName("An ADMIN does not see the values of a survey that is still open, abstentions included")
    void getCourseKpis_adminOpenSurvey_hidesTheValuesAndTheAbstentions() throws Exception {
        // GIVEN: enough answers, but the survey has not closed
        givenSurvey("C-1", 5, 5, 3, false);

        // WHEN
        final ResultActions result = mockMvc.perform(asRole(get(COURSE_URL, "C-1"), "ADMIN"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.responses").value(10))
                .andExpect(jsonPath("$.available_after_course_close").value(true))
                .andExpect(jsonPath("$.abstentions").value(nullValue()))
                .andExpect(jsonPath("$.satisfied_pct").value(nullValue()))
                .andExpect(jsonPath("$.detractor_pct").value(nullValue()))
                .andExpect(jsonPath("$.distribution").isEmpty());
    }

    @Test
    @DisplayName("An ADMIN does not see the values of a course below PAR-18, even with a closed survey")
    void getCourseKpis_adminFewAnswers_hidesTheValues() throws Exception {
        // GIVEN: 3 answers and the survey closed
        givenSurvey("C-1", 1, 2, 4, true);

        // WHEN
        final ResultActions result = mockMvc.perform(asRole(get(COURSE_URL, "C-1"), "ADMIN"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.responses").value(3))
                .andExpect(jsonPath("$.insufficient_sample").value(true))
                .andExpect(jsonPath("$.abstentions").value(nullValue()))
                .andExpect(jsonPath("$.satisfied_pct").value(nullValue()));
    }

    @Test
    @DisplayName("A course without a survey summary answers zero responses and nothing else")
    void getCourseKpis_adminCourseWithoutSummary_returnsZeroResponses() throws Exception {
        // GIVEN: a course without summary
        final String courseWithoutSummary = "C-9";

        // WHEN
        final ResultActions result = mockMvc.perform(asRole(get(COURSE_URL, courseWithoutSummary), "ADMIN"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value("C-9"))
                .andExpect(jsonPath("$.responses").value(0))
                .andExpect(jsonPath("$.insufficient_sample").value(false))
                .andExpect(jsonPath("$.available_after_course_close").value(false))
                .andExpect(jsonPath("$.abstentions").value(nullValue()));
    }

    @Test
    @DisplayName("An ADMIN reads a course and its course scope is applied to the transaction")
    void getCourseKpis_admin_appliesTheCourseScopeToTheTransaction() throws Exception {
        // GIVEN
        givenSurvey("C-1", 5, 5, 0, true);

        // WHEN
        final ResultActions result = mockMvc.perform(asRole(get(COURSE_URL, "C-1"), "ADMIN"));

        // THEN
        result.andExpect(status().isOk());
        verify(tenantContext).apply(ReportScope.forCourse("C-1", TestOrganizations.ORGANIZATION_ID));
    }

    @Test
    @DisplayName("A PROFESSOR of the course reads its KPIs, and the scope of that course only is applied")
    void getCourseKpis_professorMember_returns200AndAppliesTheCourseScope() throws Exception {
        // GIVEN: a closed survey with enough answers, and T02 confirms the membership
        givenSurvey("C-1", 5, 5, 3, true);
        when(teacherMembershipPort.isMember("C-1", PROFESSOR_ID,
                TestOrganizations.ORGANIZATION_ID.toString())).thenReturn(true);

        // WHEN
        final ResultActions result = mockMvc.perform(asRole(get(COURSE_URL, "C-1"), "PROFESSOR"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value("C-1"))
                .andExpect(jsonPath("$.responses").value(10))
                .andExpect(jsonPath("$.satisfied_pct").value(100.0));
        verify(tenantContext).apply(ReportScope.forCourse("C-1", TestOrganizations.ORGANIZATION_ID));
    }

    @Test
    @DisplayName("A PROFESSOR of the course still gets no values while the survey is open")
    void getCourseKpis_professorMemberOpenSurvey_hidesTheValues() throws Exception {
        // GIVEN
        givenSurvey("C-1", 5, 5, 3, false);
        when(teacherMembershipPort.isMember("C-1", PROFESSOR_ID,
                TestOrganizations.ORGANIZATION_ID.toString())).thenReturn(true);

        // WHEN
        final ResultActions result = mockMvc.perform(asRole(get(COURSE_URL, "C-1"), "PROFESSOR"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.available_after_course_close").value(true))
                .andExpect(jsonPath("$.abstentions").value(nullValue()))
                .andExpect(jsonPath("$.satisfied_pct").value(nullValue()));
    }

    @Test
    @DisplayName("A PROFESSOR who does not teach the course gets 403 and no scope is applied")
    void getCourseKpis_professorNotMember_returns403WithoutApplyingAScope() throws Exception {
        // GIVEN: a closed survey that would be fully visible; T02 answers false (fail-closed)
        givenSurvey("C-1", 5, 5, 0, true);

        // WHEN
        final ResultActions result = mockMvc.perform(asRole(get(COURSE_URL, "C-1"), "PROFESSOR"));

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        verify(tenantContext, never()).apply(any());
    }

    @Test
    @DisplayName("A PROFESSOR cannot read a course without an organization association")
    void getCourseKpis_professorOfAnotherCourse_returns403() throws Exception {
        // GIVEN: the professor teaches C-1, not C-2
        givenSurvey("C-2", 5, 5, 0, true);
        when(teacherMembershipPort.isMember("C-1", PROFESSOR_ID,
                TestOrganizations.ORGANIZATION_ID.toString())).thenReturn(true);

        // WHEN
        final ResultActions result = mockMvc.perform(asRole(get(COURSE_URL, "C-2"), "PROFESSOR"));

        // THEN
        result.andExpect(status().isNotFound());
        verify(tenantContext, never()).apply(any());
    }

    @Test
    @DisplayName("A STUDENT never reaches the KPIs")
    void getCourseKpis_student_returns403() throws Exception {
        // GIVEN
        givenSurvey("C-1", 5, 5, 0, true);

        // WHEN
        final ResultActions result = mockMvc.perform(asRole(get(COURSE_URL, "C-1"), "STUDENT"));

        // THEN
        result.andExpect(status().isForbidden());
        verify(tenantContext, never()).apply(any());
    }

    @Test
    @DisplayName("A course called ALL is denied even to an ADMIN: ALL is the marker of the platform scope")
    void getCourseKpis_courseNamedAll_isForbiddenEvenForAnAdmin() throws Exception {
        // GIVEN: an attempt to read the reserved ALL scope marker as a course
        final String reservedMarker = "ALL";

        // WHEN
        final ResultActions result = mockMvc.perform(asRole(get(COURSE_URL, reservedMarker), "ADMIN"));

        // THEN
        result.andExpect(status().isForbidden());
        verify(tenantContext, never()).apply(any());
    }

    @Test
    @DisplayName("A course called ALL is denied even to a PROFESSOR who claims to teach it")
    void getCourseKpis_courseNamedAll_isForbiddenEvenForAProfessor() throws Exception {
        // GIVEN: T02 would confirm the membership
        when(teacherMembershipPort.isMember("ALL", PROFESSOR_ID,
                TestOrganizations.ORGANIZATION_ID.toString())).thenReturn(true);

        // WHEN
        final ResultActions result = mockMvc.perform(asRole(get(COURSE_URL, "ALL"), "PROFESSOR"));

        // THEN
        result.andExpect(status().isForbidden());
        verify(tenantContext, never()).apply(any());
    }

    @Test
    @DisplayName("The platform lists the consolidated first, hides the courses that must be hidden and does not rank")
    void getPlatformKpis_admin_returnsConsolidatedThenCoursesSortedById() throws Exception {
        // GIVEN: C-1 visible, C-2 too small, C-3 still open; saved out of order on purpose
        givenSurvey("C-3", 5, 5, 0, false);
        givenSurvey("C-1", 5, 5, 2, true);
        givenSurvey("C-2", 1, 2, 0, true);

        // WHEN
        final ResultActions result = mockMvc.perform(asRole(get(PLATFORM_URL), "ADMIN"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].course_id").value("ALL"))
                .andExpect(jsonPath("$[0].responses").value(10))
                .andExpect(jsonPath("$[0].satisfied_pct").value(100.0))
                .andExpect(jsonPath("$[1].course_id").value("C-1"))
                .andExpect(jsonPath("$[1].abstentions").value(2))
                .andExpect(jsonPath("$[2].course_id").value("C-2"))
                .andExpect(jsonPath("$[2].insufficient_sample").value(true))
                .andExpect(jsonPath("$[2].abstentions").value(nullValue()))
                .andExpect(jsonPath("$[3].course_id").value("C-3"))
                .andExpect(jsonPath("$[3].available_after_course_close").value(true))
                .andExpect(jsonPath("$[3].abstentions").value(nullValue()));
    }

    @Test
    @DisplayName("Without any survey summary the platform answers only the consolidated, with no data")
    void getPlatformKpis_adminNoSummaries_returnsOnlyAnEmptyConsolidated() throws Exception {
        // GIVEN: no survey summaries exist in database

        // WHEN
        final ResultActions result = mockMvc.perform(asRole(get(PLATFORM_URL), "ADMIN"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].course_id").value("ALL"))
                .andExpect(jsonPath("$[0].responses").value(0));
    }

    @Test
    @DisplayName("An organization ADMIN gets only that organization's consolidated view")
    void getPlatformKpis_organizationAdmin_appliesOrganizationScopeToTheTransaction() throws Exception {
        // GIVEN
        givenSurvey("C-1", 5, 5, 0, true);

        // WHEN
        final ResultActions result = mockMvc.perform(asRole(get(PLATFORM_URL), "ADMIN"));

        // THEN
        result.andExpect(status().isOk());
        verify(tenantContext).apply(ReportScope.forOrganization(TestOrganizations.ORGANIZATION_ID));
    }

    @Test
    @DisplayName("A platform ADMIN without organization context cannot read organizational CSAT")
    void getPlatformKpis_platformAdminWithoutOrganization_returnsNotFound() throws Exception {
        // GIVEN
        givenSurvey("C-1", 5, 5, 0, true);

        // WHEN
        final ResultActions result = mockMvc.perform(asPlatformRole(get(PLATFORM_URL), "ADMIN"));

        // THEN
        result.andExpect(status().isNotFound());
        verify(tenantContext, never()).apply(any());
    }

    @Test
    @DisplayName("A PROFESSOR cannot read the platform view, even if they teach a course")
    void getPlatformKpis_professor_isForbiddenAndAppliesNoScope() throws Exception {
        // GIVEN
        givenSurvey("C-1", 5, 5, 0, true);
        when(teacherMembershipPort.isMember("C-1", PROFESSOR_ID,
                TestOrganizations.ORGANIZATION_ID.toString())).thenReturn(true);

        // WHEN
        final ResultActions result = mockMvc.perform(asRole(get(PLATFORM_URL), "PROFESSOR"));

        // THEN
        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        verify(tenantContext, never()).apply(any());
    }

    @Test
    @DisplayName("The page by course leaves out the consolidated, sorts and counts every matching course")
    void getPlatformCoursePage_admin_returnsTheSortedPageAndTheTotal() throws Exception {
        // GIVEN: C-1 and C-4 visible, C-2 too small
        registerCourse("C-4");
        givenSurvey("C-1", 2, 8, 0, true);
        givenSurvey("C-2", 1, 2, 0, true);
        givenSurvey("C-4", 4, 6, 0, true);
        final String body = "{\"sort\":\"responses,desc\",\"page\":0,\"size\":2}";

        // WHEN
        final ResultActions result = mockMvc.perform(asRole(post(PLATFORM_COURSES_URL), "ADMIN")
                .contentType(MediaType.APPLICATION_JSON).content(body));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(3))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].course_id").value("C-1"))
                .andExpect(jsonPath("$.content[1].course_id").value("C-4"));
        verify(tenantContext).apply(ReportScope.forOrganization(TestOrganizations.ORGANIZATION_ID));
    }

    @Test
    @DisplayName("The consolidated alone matches the first entry of the platform view")
    void getPlatformConsolidated_admin_returnsTheConsolidatedOnly() throws Exception {
        // GIVEN: C-1 visible, C-2 too small
        givenSurvey("C-1", 5, 5, 2, true);
        givenSurvey("C-2", 1, 2, 0, true);

        // WHEN
        final ResultActions result = mockMvc.perform(asRole(get(PLATFORM_URL + "/kpis"), "ADMIN"));

        // THEN
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value("ALL"))
                .andExpect(jsonPath("$.responses").value(10))
                .andExpect(jsonPath("$.abstentions").value(2));
        verify(tenantContext).apply(ReportScope.forOrganization(TestOrganizations.ORGANIZATION_ID));
    }

    @Test
    @DisplayName("A PROFESSOR cannot read the consolidated alone either")
    void getPlatformConsolidated_professor_isForbidden() throws Exception {
        // GIVEN / WHEN
        final ResultActions result = mockMvc.perform(asRole(get(PLATFORM_URL + "/kpis"), "PROFESSOR"));

        // THEN
        result.andExpect(status().isForbidden());
        verify(tenantContext, never()).apply(any());
    }

    @Test
    @DisplayName("A PROFESSOR cannot read the page by course of the platform")
    void getPlatformCoursePage_professor_isForbidden() throws Exception {
        // GIVEN
        givenSurvey("C-1", 5, 5, 0, true);

        // WHEN
        final ResultActions result = mockMvc.perform(asRole(post(PLATFORM_COURSES_URL), "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON).content("{}"));

        // THEN
        result.andExpect(status().isForbidden());
        verify(tenantContext, never()).apply(any());
    }
}
