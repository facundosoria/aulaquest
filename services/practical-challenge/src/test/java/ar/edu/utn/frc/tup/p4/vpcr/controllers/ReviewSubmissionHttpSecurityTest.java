package ar.edu.utn.frc.tup.p4.vpcr.controllers;

import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeExceptionHandler;
import ar.edu.utn.frc.tup.p4.vpcr.services.ReviewSubmissionOutcome;
import ar.edu.utn.frc.tup.p4.vpcr.services.ReviewSubmissionService;
import org.junit.jupiter.api.Test;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ReviewSubmissionController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({PracticalChallengeExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class,
        AuthzConfiguration.class})
class ReviewSubmissionHttpSecurityTest {
    private static final String PATH = "/api/practical-challenge/attempts/attempt-1/review-submission";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private AuthzProperties authzProperties;

    @org.junit.jupiter.api.BeforeEach
    void legacyRoleMode() {
        authzProperties.setMode(AuthzProperties.Mode.OFF);
    }

    @MockitoBean
    private PermissionSource permissions;

    @MockitoBean
    private ServiceTokenProvider serviceTokens;


    @MockitoBean
    private ReviewSubmissionService service;

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void studentCanSubmitThroughAuthenticatedRouteAndGetsSnakeCaseResponse() throws Exception {
        when(service.submitReview(any(), eq("50000000-0000-4000-8000-000000000001"))).thenReturn(new ReviewSubmissionOutcome(
                ReviewSubmissionEntity.builder()
                        .id(UUID.randomUUID()).attemptId("attempt-1").summary("looks good").decision("APPROVE")
                        .status("SUBMITTED").submittedAt(Instant.parse("2026-10-24T12:00:00Z"))
                        .comments(List.of()).build(), false));

        mockMvc.perform(post(PATH).headers(identity("STUDENT", "50000000-0000-4000-8000-000000000001"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"summary":"looks good","decision":"APPROVE","comments":[
                                  {"file_path":"Main.java","start_line":1,"end_line":1,
                                   "side":"NEW","severity":"MAJOR","body":"Fix this"}
                                ]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.attempt_id").value("attempt-1"))
                .andExpect(jsonPath("$.submission_id").exists())
                .andExpect(jsonPath("$.decision").value("APPROVE"));
        verify(service).submitReview(any(), eq("50000000-0000-4000-8000-000000000001"));
    }

    @Test
    void studentReadsOwnSubmissionThroughGet() throws Exception {
        when(service.findByAttemptId("attempt-1", "50000000-0000-4000-8000-000000000001")).thenReturn(java.util.Optional.of(
                ReviewSubmissionEntity.builder()
                        .id(UUID.randomUUID()).attemptId("attempt-1").summary("looks good")
                        .decision("APPROVE").status("SUBMITTED")
                        .submittedAt(Instant.parse("2026-10-24T12:00:00Z"))
                        .comments(List.of()).build()));

        mockMvc.perform(get(PATH).headers(identity("STUDENT", "50000000-0000-4000-8000-000000000001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value("attempt-1"))
                .andExpect(jsonPath("$.status").value("SUBMITTED"));
        verify(service).findByAttemptId("attempt-1", "50000000-0000-4000-8000-000000000001");
    }

    @Test
    void idempotencyReplayReturnsOkAndReadsTheHeader() throws Exception {
        when(service.submitReview(any(), eq("50000000-0000-4000-8000-000000000001"))).thenReturn(new ReviewSubmissionOutcome(
                ReviewSubmissionEntity.builder()
                        .id(UUID.randomUUID()).attemptId("attempt-1").summary("looks good").decision("APPROVE")
                        .status("SUBMITTED").submittedAt(Instant.parse("2026-10-24T12:00:00Z"))
                        .comments(List.of()).build(), true));

        mockMvc.perform(post(PATH).headers(identity("STUDENT", "50000000-0000-4000-8000-000000000001"))
                        .header("Idempotency-Key", "replay-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"summary\":\"looks good\",\"decision\":\"APPROVE\",\"comments\":[]}"))
                .andExpect(status().isOk());

        org.mockito.ArgumentCaptor<ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewSubmissionRequest> request =
                org.mockito.ArgumentCaptor.forClass(
                        ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewSubmissionRequest.class);
        verify(service).submitReview(request.capture(), eq("50000000-0000-4000-8000-000000000001"));
        org.junit.jupiter.api.Assertions.assertEquals("replay-1", request.getValue().getIdempotencyKey());
    }

    @Test
    void nullSubmissionBodyReturnsBadRequestWithoutInvokingService() throws Exception {
        mockMvc.perform(post(PATH).headers(identity("STUDENT", "50000000-0000-4000-8000-000000000001"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("null"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.detail").value("The body contains an invalid value"));
        verifyNoInteractions(service);
    }

    @Test
    void professorCannotUseStudentSubmissionRoute() throws Exception {
        mockMvc.perform(post(PATH).headers(identity("PROFESSOR", "50000000-0000-4000-8000-000000000005"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"summary":"x","decision":"APPROVE","comments":[]}
                                """))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    void missingGatewayIdentityIsRejectedBeforeServiceInvocation() throws Exception {
        mockMvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"summary":"x","decision":"APPROVE","comments":[]}
                                """))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void mutationMethodsAreNotExposedForSubmissions() throws Exception {
        mockMvc.perform(put(PATH).headers(identity("STUDENT", "50000000-0000-4000-8000-000000000001")))
                .andExpect(status().isMethodNotAllowed());
        mockMvc.perform(patch(PATH).headers(identity("STUDENT", "50000000-0000-4000-8000-000000000001")))
                .andExpect(status().isMethodNotAllowed());
        mockMvc.perform(delete(PATH).headers(identity("STUDENT", "50000000-0000-4000-8000-000000000001")))
                .andExpect(status().isMethodNotAllowed());
        verifyNoInteractions(service);
    }

    private org.springframework.http.HttpHeaders identity(String role, String userId) {
        org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.USER_ROLES, role);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }
}
