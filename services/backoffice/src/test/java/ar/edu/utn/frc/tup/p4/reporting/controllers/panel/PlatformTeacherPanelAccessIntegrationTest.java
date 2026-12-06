package ar.edu.utn.frc.tup.p4.reporting.controllers.panel;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.dtos.StudentActivitySummaryDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import ar.edu.utn.frc.tup.p4.reporting.services.CohortSummaryQuery;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end access to the teacher panel of the whole platform (HU12): the request goes
 * through the real Gateway filter, the controller and PlatformTeacherPanelServiceImpl,
 * which resolves the scope with the real ReportScopeResolver, applies the caller's
 * organization to the transaction and reads only that organization. H2 has no RLS, so the
 * policy itself is covered by ReportingRlsIntegrationTest on PostgreSQL.
 */
@Tag("integration")
@SpringBootTest(properties = {
        "app.api.private-path=/api/backoffice",
        "app.api.public-path=/api/backoffice/public"})
class PlatformTeacherPanelAccessIntegrationTest {

    private static final String PLATFORM_PANEL_PATH = "/api/backoffice/reports/platform/teacher";
    private static final String ADMIN = "c0c5941e-b886-5f54-944d-cad965f6909f";
    private static final String PROFESSOR = "ea1f484e-7d18-5547-a4f6-91f4c53d0bb2";
    private static final String STUDENT = "839ebd60-e192-525e-bbe0-246d3034e8c2";

    @Autowired
    private WebApplicationContext webApplicationContext;

    /** Read model behind the panel, so the test does not need data in H2. */
    @MockitoBean
    private CohortSummaryQuery cohortSummaryQuery;

    /** The real tenant context, watched to prove the scope reaches the transaction. */
    @MockitoSpyBean
    private TenantContext tenantContext;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        when(cohortSummaryQuery.getPlatformSummary(TestOrganizations.ORGANIZATION_ID)).thenReturn(List.of(
                StudentActivitySummaryDto.builder().courseId("CURS-1").studentId("u-1").riskLevel(RiskLevel.RED).build(),
                StudentActivitySummaryDto.builder().courseId("CURS-2").studentId("u-1").riskLevel(RiskLevel.GREEN).build()));
    }

    private static MockHttpServletRequestBuilder platformPanelAs(String userId, String roles) {
        return get(PLATFORM_PANEL_PATH)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", userId)
                .header("X-User-Roles", roles)
                .header(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString());
    }

    @Test
    @DisplayName("ADMIN reads every course of its organization, with that scope applied before the read")
    void getPlatformTeacherPanel_admin_appliesOrganizationScopeBeforeReading() throws Exception {
        // WHEN / THEN
        mockMvc.perform(platformPanelAs(ADMIN, "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.students.length()").value(2))
                .andExpect(jsonPath("$.students[0].course_id").value("CURS-1"))
                .andExpect(jsonPath("$.students[1].course_id").value("CURS-2"))
                .andExpect(jsonPath("$.risk_distribution.RED").value(1))
                .andExpect(jsonPath("$.risk_distribution.GREEN").value(1));
        // Without the organization in app.current_organization, the RLS of V150 would let no row through.
        InOrder order = inOrder(tenantContext, cohortSummaryQuery);
        order.verify(tenantContext).apply(ReportScope.forOrganization(TestOrganizations.ORGANIZATION_ID));
        order.verify(cohortSummaryQuery).getPlatformSummary(TestOrganizations.ORGANIZATION_ID);
    }

    @Test
    @DisplayName("ADMIN without an organization gets 404 and nothing is read: there is no default organization")
    void getPlatformTeacherPanel_adminWithoutOrganization_returns404WithoutReading() throws Exception {
        // WHEN / THEN
        mockMvc.perform(get(PLATFORM_PANEL_PATH)
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", ADMIN)
                        .header("X-User-Roles", "ADMIN"))
                .andExpect(status().isNotFound());
        verify(cohortSummaryQuery, never()).getPlatformSummary(any());
        verify(tenantContext, never()).apply(any());
    }

    @Test
    @DisplayName("A professor gets 403 in ErrorApi: no scope is applied and nothing is read")
    void getPlatformTeacherPanel_professor_returns403WithoutReading() throws Exception {
        // WHEN / THEN
        mockMvc.perform(platformPanelAs(PROFESSOR, "PROFESSOR"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        verify(cohortSummaryQuery, never()).getPlatformSummary(any());
        verify(tenantContext, never()).apply(any());
    }

    @Test
    @DisplayName("A student never reaches the panel of the platform")
    void getPlatformTeacherPanel_student_returns403() throws Exception {
        // WHEN / THEN
        mockMvc.perform(platformPanelAs(STUDENT, "STUDENT"))
                .andExpect(status().isForbidden());
        verify(cohortSummaryQuery, never()).getPlatformSummary(any());
    }
}
