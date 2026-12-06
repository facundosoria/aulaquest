package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationResponse;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.EngineExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.EngineInputNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRequestException;
import ar.edu.utn.frc.tup.p4.services.EvaluationService;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.SubmissionReviewTooLargeException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(EngineController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({EngineExceptionHandler.class, GlobalExceptionHandler.class, SecurityConfig.class,
        GatewayIdentityFilter.class, AuthzConfiguration.class})
class EngineControllerTest {

    private static final String EVALUATE_PATH = "/api/practical-challenge/engine/evaluate";

    private static final String VALID_BODY = """
            {"submission_id":"s-1","challenge_id":"demo-sum","language":"JAVA","code":"class Main {}"}
            """;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private EvaluationService service;

    /**
     * Boot 4's web slice has no security wiring: this brings it in so the
     * gateway filter and the method security run for real.
     */
    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void evaluatesForAStudent() throws Exception {
        when(service.evaluate(any(), any(), anyBoolean())).thenReturn(EvaluationResponse.builder()
                .status(EngineResultStatus.COMPLETED)
                .profileId("introductory")
                .testsTotal(2)
                .feedback(List.of("ok"))
                .dimensions(List.of())
                .build());

        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(user("10000000-0000-4000-8000-000000000001", "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.profile_id").value("introductory"))
                .andExpect(jsonPath("$.tests_total").value(2))
                .andExpect(jsonPath("$.feedback[0]").value("ok"));
    }

    @Test
    void tellsTheServiceWhoTheCallerIsAndWhetherTheyAreAStudent() throws Exception {
        when(service.evaluate(any(), any(), anyBoolean())).thenReturn(EvaluationResponse.builder().dimensions(List.of()).build());

        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(user("10000000-0000-4000-8000-000000000001", "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isOk());
        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isOk());

        verify(service).evaluate(any(), eq("10000000-0000-4000-8000-000000000001"), eq(true));
        verify(service).evaluate(any(), eq("20000000-0000-4000-8000-000000000001"), eq(false));
    }

    @Test
    void aCallerWithBothRolesIsNotLimitedToTheirOwnAttempts() throws Exception {
        when(service.evaluate(any(), any(), anyBoolean())).thenReturn(EvaluationResponse.builder().dimensions(List.of()).build());

        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(user("40000000-0000-4000-8000-000000000001", "STUDENT,PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isOk());

        verify(service).evaluate(any(), eq("40000000-0000-4000-8000-000000000001"), eq(false));
    }

    @Test
    void evaluatesForAProfessor() throws Exception {
        when(service.evaluate(any(), any(), anyBoolean())).thenReturn(EvaluationResponse.builder().dimensions(List.of()).build());

        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isOk());
    }

    @Test
    void rejectsACallerWithoutAnAllowedRole() throws Exception {
        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(user("10000000-0000-4000-8000-000000000006", "GUEST"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isForbidden());

        verify(service, never()).evaluate(any(), any(), anyBoolean());
    }

    @Test
    void rejectsAnUnauthenticatedCaller() throws Exception {
        mockMvc.perform(post(EVALUATE_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsARequestMissingRequiredFields() throws Exception {
        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(user("10000000-0000-4000-8000-000000000001", "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"class Main {}\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-error"))
                .andExpect(jsonPath("$.message").exists())
                .andExpect(jsonPath("$.detail").exists());
    }

    @Test
    void rejectsAMalformedBody() throws Exception {
        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(user("10000000-0000-4000-8000-000000000001", "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"language\":\"COBOL\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void translatesAnInvalidSnapshotIntoBadRequest() throws Exception {
        when(service.evaluate(any(), any(), anyBoolean())).thenThrow(new InvalidEvaluationRequestException("Unsafe file path"));

        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(user("10000000-0000-4000-8000-000000000001", "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/invalid-evaluation-request"))
                .andExpect(jsonPath("$.message").value("Unsafe file path"))
                .andExpect(jsonPath("$.detail").value("Unsafe file path"));
    }

    @Test
    void translatesAnUnknownAttemptIntoNotFound() throws Exception {
        when(service.evaluate(any(), any(), anyBoolean())).thenThrow(new AttemptNotFoundException("s-1"));

        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(user("10000000-0000-4000-8000-000000000001", "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/attempt-not-found"));
    }

    @Test
    void mapsAProfessorOutsideTheCourseToAccessDenied() throws Exception {
        when(service.evaluate(any(), any(), anyBoolean()))
                .thenThrow(new AssessmentAccessDeniedException());

        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(user("20000000-0000-4000-8000-000000000001", "PROFESSOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    @Test
    void translatesAnUnknownChallengeIntoNotFound() throws Exception {
        when(service.evaluate(any(), any(), anyBoolean())).thenThrow(new EngineInputNotFoundException("Challenge tests", "demo-sum"));

        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(user("10000000-0000-4000-8000-000000000001", "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/engine-input-not-found"))
                .andExpect(jsonPath("$.message").value("Challenge tests not found: demo-sum"))
                .andExpect(jsonPath("$.detail").value("Challenge tests not found: demo-sum"));
    }

    @Test
    void answersConflictWhenTheAttemptHasNoFrozenSubmission() throws Exception {
        when(service.evaluate(any(), any(), anyBoolean()))
                .thenThrow(new RepositoryConflictException("The attempt has no frozen submission"));

        evaluateAsStudent().andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/repository-conflict"));
    }

    @Test
    void answersServiceUnavailableWhenTheGitProviderFails() throws Exception {
        when(service.evaluate(any(), any(), anyBoolean()))
                .thenThrow(new ProviderTransientException("provider down"));

        evaluateAsStudent().andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/provider-unavailable"));
    }

    @Test
    void answersServiceUnavailableWhenTheCourseHasNoGitWorkspace() throws Exception {
        when(service.evaluate(any(), any(), anyBoolean()))
                .thenThrow(new WorkspaceNotConfiguredException("no workspace"));

        evaluateAsStudent().andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/workspace-not-configured"));
    }

    @Test
    void answersBadGatewayWithoutTheProviderDetailWhenTheProviderRejectsTheRead() throws Exception {
        when(service.evaluate(any(), any(), anyBoolean()))
                .thenThrow(new ProviderClientException("secret provider detail"));

        evaluateAsStudent().andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/provider-rejected"))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("secret provider detail"))));
    }

    @Test
    void answersPayloadTooLargeWhenTheDeliveredCommitExceedsTheReviewLimits() throws Exception {
        when(service.evaluate(any(), any(), anyBoolean())).thenThrow(new SubmissionReviewTooLargeException());

        evaluateAsStudent().andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/submission-too-large"));
    }

    private org.springframework.test.web.servlet.ResultActions evaluateAsStudent() throws Exception {
        return mockMvc.perform(post(EVALUATE_PATH)
                .headers(user("10000000-0000-4000-8000-000000000001", "STUDENT"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_BODY));
    }

    private HttpHeaders user(String userId, String roles) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ROLES, roles);
        return headers;
    }
}
