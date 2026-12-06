package ar.edu.utn.frc.tup.p4.attempts.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.GradeRevisionQueries;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Verifies the role rules and paging bounds of the grade rectification reads. */
@SpringBootTest
@AutoConfigureMockMvc
@SuppressWarnings("PMD.CommentSize")
class GradeRevisionControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Value("${app.api.private-path}")
    private String privatePath;

    @MockitoBean
    private GradeRevisionQueries queries;

    @Test
    void studentsCannotReadAnyRectificationRoute() throws Exception {
        for (String path : new String[] {attemptPath(), "/admin/rectifications", "/admin/rectifications/conflicts"}) {
            mockMvc.perform(as("STUDENT", get(privatePath + path))).andExpect(status().isForbidden());
        }
        verifyNoInteractions(queries);
    }

    @Test
    void professorsReadAttemptHistoryButNotTheAdministrativeListings() throws Exception {
        mockMvc.perform(as("PROFESSOR", get(privatePath + attemptPath()))).andExpect(status().isOk());
        mockMvc.perform(as("PROFESSOR", get(privatePath + "/admin/rectifications")))
                .andExpect(status().isForbidden());
        mockMvc.perform(as("PROFESSOR", get(privatePath + "/admin/rectifications/conflicts")))
                .andExpect(status().isForbidden());
    }

    @Test
    void servicesCannotReadAnyRectificationRoute() throws Exception {
        // G05 contract v0.2, option B: Tema 05 reads nothing from Motor.
        for (String path : new String[] {attemptPath(), "/admin/rectifications"}) {
            mockMvc.perform(asService("practical-challenge-service", get(privatePath + path)))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(queries);
    }

    @Test
    void anonymousCallersAreUnauthorized() throws Exception {
        mockMvc.perform(get(privatePath + "/admin/rectifications")).andExpect(status().isUnauthorized());
        verifyNoInteractions(queries);
    }

    @Test
    void administrativeListingsRequireOrganizationEvenWithLegacyAuthorization() throws Exception {
        for (String path : new String[] {"/admin/rectifications", "/admin/rectifications/conflicts"}) {
            mockMvc.perform(get(privatePath + path).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                            .header(IdentityHeaders.USER_ID, UUID.randomUUID().toString())
                            .header(IdentityHeaders.USER_ROLES, "ADMIN"))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(queries);
    }

    @Test
    void unknownStatusOrNegativeAgeIsRejected() throws Exception {
        mockMvc.perform(as("ADMIN", get(privatePath + "/admin/rectifications").param("status", "DONE")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(as("ADMIN", get(privatePath + "/admin/rectifications").param("min_age_minutes", "-1")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(queries);
    }

    @Test
    void administrativeListingsIgnoreClientSortAndCapThePageSize() throws Exception {
        when(queries.byStatus(eq("PENDING"), eq(Duration.ZERO), eq(TestOrganizations.TEST_ORGANIZATION), any()))
                .thenReturn(Page.empty());

        mockMvc.perform(as("ADMIN", get(privatePath + "/admin/rectifications")
                        .param("status", "PENDING").param("size", "5000").param("sort", "missing,desc")))
                .andExpect(status().isOk());

        ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);
        verify(queries).byStatus(eq("PENDING"), eq(Duration.ZERO), eq(TestOrganizations.TEST_ORGANIZATION), page.capture());
        assertThat(page.getValue().getPageSize()).isEqualTo(GradeRevisionController.MAX_PAGE_SIZE);
        assertThat(page.getValue().getSort().isUnsorted()).isTrue();
    }

    private static String attemptPath() {
        return "/challenges/" + UUID.randomUUID() + "/intentos/" + UUID.randomUUID() + "/rectificaciones";
    }

    private static MockHttpServletRequestBuilder asService(String serviceId,
            MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                .header(IdentityHeaders.SERVICE_ID, serviceId)
                .header(IdentityHeaders.SERVICE_SCOPES, "MS,practical-challenge.rectification.read");
    }

    private static MockHttpServletRequestBuilder as(String role, MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, UUID.randomUUID().toString())
                .header(IdentityHeaders.USER_ROLES, role)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID);
    }
}
