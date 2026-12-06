package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.dtos.AttemptCreateRequest;
import ar.edu.utn.frc.tup.p4.dtos.AttemptResponse;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineException;
import org.springframework.http.HttpStatus;
import ar.edu.utn.frc.tup.p4.services.AttemptService;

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

import java.time.Instant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(LocalAttemptCreationController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({PracticalChallengeExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class})
class LocalAttemptCreationControllerTest {

    private static final String ACCESS_DENIED_TYPE = "https://tpi.utn.frc/errors/access-denied";

    private static final String UNAUTHENTICATED_TYPE = "https://tpi.utn.frc/errors/unauthenticated";

    private static final String VALIDATION_ERROR_TYPE = "https://tpi.utn.frc/errors/validation-error";

    private static final String ATTEMPT_ID = "8be1f600-32c8-4526-8a9f-8f16982bc33c";

    private static final String CHALLENGE_ID = "c937b369-6e98-4433-94be-c3bc40908841";

    private static final String STUDENT_ID = "b5d151f1-9f08-45fd-b067-3bb163021b10";

    private static final String REQUEST_BODY = "{\"attempt_id\":\"" + ATTEMPT_ID
            + "\",\"practical_challenge_id\":\"" + CHALLENGE_ID + "\","
            + "\"student_id\":\"" + STUDENT_ID + "\","
            + "\"course_cohort_id\":\"0d4680bb-8249-4c33-b468-307b55bd0031\"}";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AttemptService service;

    /**
     * Boot 4's web slice has no security wiring: this brings it in so the
     * gateway filter and the method security run for real.
     */
    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void startsAnAttemptWhenCalledByAnotherMicroservice() throws Exception {
        when(service.start(eq(new AttemptCreateRequest(ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID,
                        "0d4680bb-8249-4c33-b468-307b55bd0031")), eq(null), eq(false)))
                .thenReturn(new AttemptResponse(
                        ATTEMPT_ID,
                        CHALLENGE_ID,
                        "Add two numbers",
                        Instant.parse("2026-09-17T12:00:00Z"),
                        "STARTED",
                        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                        null,
                        null,
                        CHALLENGE_ID
                ));

        mockMvc.perform(post("/api/practical-challenge/attempts")
                        .headers(service("MS"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(REQUEST_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("STARTED"));
    }

    @Test
    void mapsARefactoringBaselineGateToConflict() throws Exception {
        when(service.start(any(), eq(null), eq(false))).thenThrow(new RefactoringBaselineException(
                HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY,
                "The latest baseline is PENDING"));

        mockMvc.perform(post("/api/practical-challenge/attempts")
                        .headers(service("MS"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(REQUEST_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRACTICAL_REFACTORING_BASELINE_NOT_READY"));
    }

    @Test
    void startsAnAttemptFromMotorsExactFourFieldBody() throws Exception {
        String motorCourseId = "0d4680bb-8249-4c33-b468-307b55bd0031";
        String motorBody = "{\"attempt_id\":\"" + ATTEMPT_ID
                + "\",\"practical_challenge_id\":\"" + CHALLENGE_ID + "\","
                + "\"student_id\":\"" + STUDENT_ID + "\","
                + "\"course_id\":\"" + motorCourseId + "\"}";
        when(service.start(argThat(request -> request != null
                        && motorCourseId.equals(request.getCourseId())
                        && request.getCourseCohortId() == null), eq(null), eq(false)))
                .thenReturn(new AttemptResponse(ATTEMPT_ID, CHALLENGE_ID, "Add two numbers",
                        Instant.parse("2026-09-17T12:00:00Z"), "STARTED", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", motorCourseId, null, CHALLENGE_ID));

        mockMvc.perform(post("/api/practical-challenge/attempts")
                        .headers(service("MS"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(motorBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(ATTEMPT_ID))
                .andExpect(jsonPath("$.practical_challenge_id").value(CHALLENGE_ID))
                .andExpect(jsonPath("$.status").value("STARTED"))
                .andExpect(jsonPath("$.requested_course_id").value(motorCourseId));
    }

    @Test
    void rejectsARequestWithNeitherCohortNorCourseId() throws Exception {
        String body = "{\"attempt_id\":\"" + ATTEMPT_ID
                + "\",\"practical_challenge_id\":\"" + CHALLENGE_ID + "\","
                + "\"student_id\":\"" + STUDENT_ID + "\"}";

        mockMvc.perform(post("/api/practical-challenge/attempts")
                        .headers(service("MS"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(VALIDATION_ERROR_TYPE));

        verifyNoInteractions(service);
    }

    @Test
    void rejectsANonUuidCourseIdWhenThereIsNoCohort() throws Exception {
        String body = "{\"attempt_id\":\"" + ATTEMPT_ID
                + "\",\"practical_challenge_id\":\"" + CHALLENGE_ID + "\","
                + "\"student_id\":\"" + STUDENT_ID + "\",\"course_id\":\"course-1\"}";

        mockMvc.perform(post("/api/practical-challenge/attempts")
                        .headers(service("MS"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(VALIDATION_ERROR_TYPE));

        verifyNoInteractions(service);
    }

    @Test
    void anExplicitCohortStillWinsWhenCourseIdIsNotAUuid() throws Exception {
        String body = REQUEST_BODY.replace("}", ",\"course_id\":\"course-1\"}");

        mockMvc.perform(post("/api/practical-challenge/attempts")
                        .headers(service("MS"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());

        verify(service).start(argThat(request -> request != null
                && "0d4680bb-8249-4c33-b468-307b55bd0031".equals(request.getCourseCohortId())), eq(null), eq(false));
    }

    @Test
    void readsTheLlmPermissionFromTheSnakeCaseWireField() throws Exception {
        String body = REQUEST_BODY.replace("}", ",\"llm_allowed\":false}");

        mockMvc.perform(post("/api/practical-challenge/attempts")
                        .headers(service("MS"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());

        verify(service).start(argThat(request -> request != null
                && Boolean.FALSE.equals(request.getLlmAllowed())), eq(null), eq(false));
    }

    @Test
    void rejectsStartingAnAttemptAsAPlainUser() throws Exception {
        mockMvc.perform(post("/api/practical-challenge/attempts")
                        .headers(user(STUDENT_ID, "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(REQUEST_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(ACCESS_DENIED_TYPE));

        verify(service, never()).start(eq(new AttemptCreateRequest(ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID,
                "0d4680bb-8249-4c33-b468-307b55bd0031")), eq(null), eq(false));
    }

    @Test
    void readsTheDeadlineMotorSendsWithTheAttempt() throws Exception {
        String withDeadline = REQUEST_BODY.replace("}", ",\"deadline\":\"2999-01-01T12:00:00Z\"}");

        mockMvc.perform(post("/api/practical-challenge/attempts")
                        .headers(service("MS"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(withDeadline));

        verify(service).start(argThat(request ->
                Instant.parse("2999-01-01T12:00:00Z").equals(request.getDeadline())), eq(null), eq(false));
    }

    @Test
    void refusesADeadlineThatAlreadyPassedBeforeProvisioning() throws Exception {
        String pastDeadline = REQUEST_BODY.replace("}", ",\"deadline\":\"2020-01-01T12:00:00Z\"}");

        mockMvc.perform(post("/api/practical-challenge/attempts")
                        .headers(service("MS"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pastDeadline))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void rejectsNonUuidIdentifiersBeforeProvisioning() throws Exception {
        String invalidBody = REQUEST_BODY.replace(ATTEMPT_ID, "attempt-1");

        mockMvc.perform(post("/api/practical-challenge/attempts")
                        .headers(service("MS"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidBody))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void rejectsStartingAnAttemptAsAServiceWithoutTheMsRole() throws Exception {
        mockMvc.perform(post("/api/practical-challenge/attempts")
                        .headers(service("other.scope"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(REQUEST_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value(ACCESS_DENIED_TYPE));
    }

    @Test
    void rejectsStartingAnAttemptWithoutIdentity() throws Exception {
        mockMvc.perform(post("/api/practical-challenge/attempts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(REQUEST_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value(UNAUTHENTICATED_TYPE));
    }

    private HttpHeaders user(String userId, String roles) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.USER_ROLES, roles);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }

    private HttpHeaders service(String scopes) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "attempts-notifier-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, "MS".equals(scopes)
                ? "MS,practical-challenge.ping.read" : scopes);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }
}
