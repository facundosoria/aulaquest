package ar.edu.utn.frc.tup.p4.attempts.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.attempts.service.CourseArchiveReadinessService;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.CourseArchiveReadinessResponse;
import ar.edu.utn.frc.tup.p4.shared.error.ArchiveReadinessUnavailableException;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Verifies course archive readiness service-to-service authorization, wire naming and 503 mapping. */
@SpringBootTest
@AutoConfigureMockMvc
@SuppressWarnings("PMD.CommentSize")
class CourseArchiveReadinessControllerTest {

    private static final UUID COURSE_ID = UUID.randomUUID();

    @Autowired
    private MockMvc mockMvc;

    @Value("${app.api.private-path}")
    private String privatePath;

    @MockitoBean
    private CourseArchiveReadinessService readinessService;

    @Test
    @DisplayName("Authorized course-service with attempts.archive.read scope receives readiness in snake_case")
    void serviceWithCorrectScopesCanQueryArchiveReadiness() throws Exception {
        when(readinessService.summarize(eq(TestOrganizations.TEST_ORGANIZATION), eq(COURSE_ID)))
                .thenReturn(new CourseArchiveReadinessResponse(COURSE_ID, true, 0, 0, 15));

        mockMvc.perform(get(archiveUrl(COURSE_ID.toString()))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "course-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,attempts.archive.read")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .param("organization_id", TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value(COURSE_ID.toString()))
                .andExpect(jsonPath("$.ready").value(true))
                .andExpect(jsonPath("$.open_count").value(0))
                .andExpect(jsonPath("$.missing_score_count").value(0))
                .andExpect(jsonPath("$.completed_result_count").value(15))
                .andExpect(jsonPath("$.courseId").doesNotExist())
                .andExpect(jsonPath("$.openCount").doesNotExist());

        verify(readinessService).summarize(TestOrganizations.TEST_ORGANIZATION, COURSE_ID);
    }

    @Test
    @DisplayName("Rejects a service request without organization context")
    void rejectsMissingOrganization() throws Exception {
        mockMvc.perform(get(archiveUrl(COURSE_ID.toString()))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "course-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,attempts.archive.read"))
                .andExpect(status().isForbidden());

        verify(readinessService, never()).summarize(any(), any());
    }

    @Test
    @DisplayName("Rejects calls from other services even when they supply the attempts.archive.read scope")
    void rejectsDifferentServiceIdEvenWithScope() throws Exception {
        mockMvc.perform(get(archiveUrl(COURSE_ID.toString()))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "users-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,attempts.archive.read"))
                .andExpect(status().isForbidden());

        verify(readinessService, never()).summarize(any(), any());
    }

    @Test
    @DisplayName("Rejects course-service when missing the attempts.archive.read scope")
    void rejectsCourseServiceWithoutScope() throws Exception {
        mockMvc.perform(get(archiveUrl(COURSE_ID.toString()))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "course-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS"))
                .andExpect(status().isForbidden());

        verify(readinessService, never()).summarize(any(), any());
    }

    @Test
    @DisplayName("Rejects user principals even with administrator role")
    void rejectsUserPrincipalsEvenIfAdmin() throws Exception {
        mockMvc.perform(get(archiveUrl(COURSE_ID.toString()))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, UUID.randomUUID().toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isForbidden());

        verify(readinessService, never()).summarize(any(), any());
    }

    @Test
    @DisplayName("Rejects anonymous request without identity headers with 401 Unauthorized")
    void rejectsAnonymousCallers() throws Exception {
        mockMvc.perform(get(archiveUrl(COURSE_ID.toString())))
                .andExpect(status().isUnauthorized());

        verify(readinessService, never()).summarize(any(), any());
    }

    @Test
    @DisplayName("Maps ArchiveReadinessUnavailableException to RFC 9457 503 problem detail with Retry-After")
    void mapsArchiveReadinessUnavailableExceptionTo503() throws Exception {
        when(readinessService.summarize(eq(TestOrganizations.TEST_ORGANIZATION), eq(COURSE_ID)))
                .thenThrow(new ArchiveReadinessUnavailableException(new RuntimeException("DB unreachable")));

        mockMvc.perform(get(archiveUrl(COURSE_ID.toString()))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "course-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,attempts.archive.read")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .param("organization_id", TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "5"))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/service-unavailable"));
    }

    @Test
    @DisplayName("Rejects malformed non-UUID cohort path variable with 400 Bad Request")
    void rejectsMalformedCourseUuid() throws Exception {
        mockMvc.perform(get(archiveUrl("not-a-uuid"))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "course-service")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,attempts.archive.read"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    private String archiveUrl(String courseId) {
        return privatePath + "/courses/" + courseId + "/archive-readiness";
    }

    private static UUID any() {
        return org.mockito.ArgumentMatchers.any();
    }
}
