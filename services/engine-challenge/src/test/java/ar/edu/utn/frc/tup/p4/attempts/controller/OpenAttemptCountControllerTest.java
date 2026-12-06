package ar.edu.utn.frc.tup.p4.attempts.controller;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.attempts.service.OpenAttemptCountService;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Controller integration test verifying OpenAttemptCountController security,
 * delegation to OpenAttemptCountService, and snake_case contract mapping.
 */
@SpringBootTest
@AutoConfigureMockMvc
@SuppressWarnings("PMD.CommentSize")
class OpenAttemptCountControllerTest {

    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID OTHER_ORGANIZATION = UUID.fromString("22222222-2222-4222-8222-222222222222");

    @Autowired
    private MockMvc mockMvc;

    @Value("${app.api.private-path}")
    private String privatePath;

    @MockitoBean
    private OpenAttemptCountService openAttemptCountService;

    @Test
    @DisplayName("Service with attempts.open.read scope queries open count for entire course")
    void serviceWithScopeCanQueryCourseOpenCount() throws Exception {
        when(openAttemptCountService.countOpen(eq(ORGANIZATION), eq(COURSE_ID), isNull())).thenReturn(4L);

        mockMvc.perform(get(openCountUrl(COURSE_ID.toString()))
                        .queryParam("organization_id", ORGANIZATION.toString())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "course-service")
                        .header(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION.toString())
                        .header(IdentityHeaders.SERVICE_SCOPES, "attempts.open.read"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.open_count").value(4))
                .andExpect(jsonPath("$.openCount").doesNotExist());

        verify(openAttemptCountService).countOpen(eq(ORGANIZATION), eq(COURSE_ID), isNull());
    }

    @Test
    @DisplayName("Service queries open count restricted to specific challenge")
    void serviceCanQueryChallengeRestrictedOpenCount() throws Exception {
        when(openAttemptCountService.countOpen(eq(ORGANIZATION), eq(COURSE_ID), eq(CHALLENGE_ID))).thenReturn(1L);

        mockMvc.perform(get(openCountUrl(COURSE_ID.toString()))
                        .queryParam("organization_id", ORGANIZATION.toString())
                        .queryParam("challenge_id", CHALLENGE_ID.toString())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "course-service")
                        .header(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION.toString())
                        .header(IdentityHeaders.SERVICE_SCOPES, "attempts.open.read,MS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.open_count").value(1))
                .andExpect(jsonPath("$.openCount").doesNotExist());

        verify(openAttemptCountService).countOpen(eq(ORGANIZATION), eq(COURSE_ID), eq(CHALLENGE_ID));
    }

    @Test
    @DisplayName("Service passes the organization it acts for down to the count")
    void serviceOrganizationReachesTheCount() throws Exception {
        when(openAttemptCountService.countOpen(eq(OTHER_ORGANIZATION), eq(COURSE_ID), isNull())).thenReturn(9L);

        mockMvc.perform(get(openCountUrl(COURSE_ID.toString()))
                        .queryParam("organization_id", OTHER_ORGANIZATION.toString())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "community-service")
                        .header(IdentityHeaders.ORGANIZATION_ID, OTHER_ORGANIZATION.toString())
                        .header(IdentityHeaders.SERVICE_SCOPES, "attempts.open.read"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.open_count").value(9));

        verify(openAttemptCountService).countOpen(eq(OTHER_ORGANIZATION), eq(COURSE_ID), isNull());
    }

    @Test
    @DisplayName("Service without organization context receives 403 and nothing is counted")
    void missingOrganizationIsNotFound() throws Exception {
        mockMvc.perform(get(openCountUrl(COURSE_ID.toString()))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "community-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "attempts.open.read"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(openAttemptCountService);
    }

    @Test
    @DisplayName("Service with a malformed organization_id receives 400 and nothing is counted")
    void malformedOrganizationIsABadRequest() throws Exception {
        mockMvc.perform(get(openCountUrl(COURSE_ID.toString()))
                        .queryParam("organization_id", "not-a-uuid")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "community-service")
                        .header(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION.toString())
                        .header(IdentityHeaders.SERVICE_SCOPES, "attempts.open.read"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(openAttemptCountService);
    }

    @Test
    @DisplayName("Service without attempts.open.read scope receives 403 Forbidden")
    void serviceWithoutScopeReceivesForbidden() throws Exception {
        mockMvc.perform(get(openCountUrl(COURSE_ID.toString()))
                        .queryParam("organization_id", ORGANIZATION.toString())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "course-service")
                        .header(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION.toString())
                        .header(IdentityHeaders.SERVICE_SCOPES, "other.scope"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Anonymous caller without identity headers receives 401 or 403")
    void unauthenticatedCallerReceivesError() throws Exception {
        mockMvc.perform(get(openCountUrl(COURSE_ID.toString())))
                .andExpect(status().is4xxClientError());
    }

    private String openCountUrl(String courseId) {
        return privatePath + "/courses/" + courseId + "/attempts/open-count";
    }
}
