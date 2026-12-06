package ar.edu.utn.frc.tup.p4.reporting.controllers.panel;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.dtos.CohortRosterDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.CohortSummaryQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TeacherMembershipPort;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end access to the teacher panel (#311, HU12 CA1/CA3): the request goes
 * through the real Gateway filter, the controller and TeacherPanelServiceImpl,
 * which resolves the scope with the real ReportScopeResolver and applies it to
 * the transaction. H2 has no RLS, so the policies themselves are covered by
 * ReportingRlsIntegrationTest on PostgreSQL.
 */
@Tag("integration")
@SpringBootTest(properties = {
        "app.api.private-path=/api/backoffice",
        "app.api.public-path=/api/backoffice/public"})
class TeacherPanelAccessIntegrationTest {

    private static final String PANEL_PATH = "/api/backoffice/reports/courses/{courseId}/teacher";
    private static final String COURSE = "CURS-2W2";
    private static final String PROFESSOR = "ea1f484e-7d18-5547-a4f6-91f4c53d0bb2";

    @Autowired
    private WebApplicationContext webApplicationContext;

    /** Read model behind the panel, so the test does not need data in H2. */
    @MockitoBean
    private CohortSummaryQuery cohortSummaryQuery;

    /** T02 membership: a mock answers false (fail-closed) unless a test says otherwise. */
    @MockitoBean
    private TeacherMembershipPort teacherMembershipPort;

    /** Course ownership learned from trusted Courses events. */
    @MockitoBean
    private CourseOrganizationRepository courseOrganizationRepository;

    /** The real tenant context, watched to prove the scope reaches the transaction. */
    @MockitoSpyBean
    private TenantContext tenantContext;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        when(cohortSummaryQuery.getCohortRoster(COURSE)).thenReturn(List.of(
                CohortRosterDto.builder().courseId(COURSE).studentId("u-1").source("T03_DERIVED").build()));
        when(cohortSummaryQuery.getCohortSummary(COURSE)).thenReturn(List.of());
        when(courseOrganizationRepository.findById(COURSE)).thenReturn(Optional.of(courseOrganization(COURSE)));
    }

    private static MockHttpServletRequestBuilder panelAs(String userId, String roles, String courseId) {
        return get(PANEL_PATH, courseId)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", userId)
                .header("X-User-Roles", roles)
                .header(OrganizationContext.ORGANIZATION_HEADER,
                        TestOrganizations.ORGANIZATION_ID.toString());
    }

    private static CourseOrganization courseOrganization(String courseId) {
        CourseOrganization courseOrganization = new CourseOrganization();
        courseOrganization.setCourseId(courseId);
        courseOrganization.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        return courseOrganization;
    }

    @Test
    @DisplayName("ADMIN reads the panel and its course scope is applied to the transaction")
    void getTeacherPanel_admin_returns200AndAppliesCourseScope() throws Exception {
        // WHEN / THEN
        mockMvc.perform(panelAs("c0c5941e-b886-5f54-944d-cad965f6909f", "ADMIN", COURSE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value(COURSE));
        // At least once: the report applies it, and so does the lives read when the course has students.
        verify(tenantContext, atLeastOnce()).apply(ReportScope.forCourse(COURSE, TestOrganizations.ORGANIZATION_ID));
    }

    @Test
    @DisplayName("A professor of the course reads its panel (CA1)")
    void getTeacherPanel_professorMember_returns200() throws Exception {
        // GIVEN
        when(teacherMembershipPort.isMember(COURSE, PROFESSOR,
                TestOrganizations.ORGANIZATION_ID.toString())).thenReturn(true);

        // WHEN / THEN
        mockMvc.perform(panelAs(PROFESSOR, "PROFESSOR", COURSE))
                .andExpect(status().isOk());
        verify(tenantContext, atLeastOnce()).apply(ReportScope.forCourse(COURSE, TestOrganizations.ORGANIZATION_ID));
    }

    @Test
    @DisplayName("A professor requesting a course owned elsewhere gets 404 and no data is read (CA3)")
    void getTeacherPanel_professorNotMember_returns404WithoutReading() throws Exception {
        // WHEN / THEN
        mockMvc.perform(panelAs(PROFESSOR, "PROFESSOR", "CURS-2W3"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
        verify(cohortSummaryQuery, never()).getCohortRoster(anyString());
        verify(cohortSummaryQuery, never()).getCohortSummary(anyString());
        verify(tenantContext, never()).apply(any());
    }

    @Test
    @DisplayName("Asking for a course named like the ALL marker is 403, even for a professor")
    void getTeacherPanel_courseNamedAll_returns403() throws Exception {
        // WHEN / THEN
        mockMvc.perform(panelAs(PROFESSOR, "PROFESSOR", "ALL"))
                .andExpect(status().isForbidden());
        verify(tenantContext, never()).apply(any());
    }

    @Test
    @DisplayName("A student never reaches the panel")
    void getTeacherPanel_student_returns403() throws Exception {
        // WHEN / THEN
        mockMvc.perform(panelAs("acbd9131-0977-5d4b-8ad6-6dff310c7c03", "STUDENT", COURSE))
                .andExpect(status().isForbidden());
        verify(cohortSummaryQuery, never()).getCohortRoster(anyString());
    }
}
