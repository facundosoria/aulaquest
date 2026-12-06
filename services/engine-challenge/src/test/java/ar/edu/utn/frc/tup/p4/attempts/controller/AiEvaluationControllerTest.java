package ar.edu.utn.frc.tup.p4.attempts.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptAiEvaluationService;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AiEvaluationRequest;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptResultConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;

/** Verifies deferred AI evaluation HTTP authorization, payload bounds, wire naming and RFC 9457 error mappings. */
@SpringBootTest
@AutoConfigureMockMvc
@SuppressWarnings("PMD.CommentSize")
class AiEvaluationControllerTest {

    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final UUID SOURCE_EVENT_ID = UUID.randomUUID();
    private static final UUID COURSE_COHORT_ID = UUID.randomUUID();
    private static final UUID LEARNER_ID = UUID.randomUUID();
    private static final UUID RUBRIC_VERSION_ID = UUID.randomUUID();

    @Autowired
    private MockMvc mockMvc;

    @Value("${app.api.private-path}")
    private String privatePath;

    @MockitoBean
    private AttemptAiEvaluationService evaluations;

    @Test
    @DisplayName("Authorized practical-challenge-service with ai-evaluation.write scope forwards evaluation and receives 200 OK")
    void practicalServiceWithScopeCanForwardAiEvaluation() throws Exception {
        String body = String.format("""
                {
                    "source_event_id": "%s",
                    "source_event_type": "TUTOR_RUBRIC_EVALUATION",
                    "course_cohort_id": "%s",
                    "learner_id": "%s",
                    "score_uso_ia": 88,
                    "rubric_version_id": "%s",
                    "occurred_at": "2026-10-14T03:00:00Z"
                }
                """, SOURCE_EVENT_ID, COURSE_COHORT_ID, LEARNER_ID, RUBRIC_VERSION_ID);

        mockMvc.perform(post(aiEvaluationUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "practical-challenge-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,practical-challenge.ai-evaluation.write")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());

        ArgumentCaptor<AiEvaluationRequest> captor = ArgumentCaptor.forClass(AiEvaluationRequest.class);
        verify(evaluations).receive(eq(ATTEMPT_ID), captor.capture(), eq(TestOrganizations.TEST_ORGANIZATION));
        AiEvaluationRequest captured = captor.getValue();
        assertThat(captured.sourceEventId()).isEqualTo(SOURCE_EVENT_ID);
        assertThat(captured.sourceEventType()).isEqualTo("TUTOR_RUBRIC_EVALUATION");
        assertThat(captured.courseCohortId()).isEqualTo(COURSE_COHORT_ID);
        assertThat(captured.learnerId()).isEqualTo(LEARNER_ID);
        assertThat(captured.aiUsageScore()).isEqualTo(88);
        assertThat(captured.rubricVersionId()).isEqualTo(RUBRIC_VERSION_ID);
    }

    @Test
    @DisplayName("Rejects different service identity even when it presents the correct scope")
    void rejectsDifferentServiceIdEvenWithScope() throws Exception {
        mockMvc.perform(post(aiEvaluationUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "users-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,practical-challenge.ai-evaluation.write")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload(80)))
                .andExpect(status().isForbidden());

        verify(evaluations, never()).receive(any(), any(), any());
    }

    @Test
    @DisplayName("Rejects practical-challenge-service when missing the ai-evaluation.write scope")
    void rejectsPracticalServiceWithoutScope() throws Exception {
        mockMvc.perform(post(aiEvaluationUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "practical-challenge-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload(80)))
                .andExpect(status().isForbidden());

        verify(evaluations, never()).receive(any(), any(), any());
    }

    @Test
    @DisplayName("Rejects user principals even with administrator role")
    void rejectsUserPrincipalsEvenIfAdmin() throws Exception {
        mockMvc.perform(post(aiEvaluationUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, UUID.randomUUID().toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload(80)))
                .andExpect(status().isForbidden());

        verify(evaluations, never()).receive(any(), any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "PROFESSOR", "ADMIN"})
    @DisplayName("Rejects unauthorized user principal with 403 Forbidden even with an empty payload body")
    void rejectsUserPrincipalWithEmptyPayloadAsForbidden(String role) throws Exception {
        mockMvc.perform(post(aiEvaluationUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, UUID.randomUUID().toString())
                        .header(IdentityHeaders.USER_ROLES, role)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());

        verify(evaluations, never()).receive(any(), any(), any());
    }

    @Test
    @DisplayName("Rejects foreign service principal without MS role with 403 Forbidden even with an empty payload body")
    void rejectsForeignServicePrincipalWithEmptyPayloadAsForbidden() throws Exception {
        mockMvc.perform(post(aiEvaluationUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "users-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "users.read")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());

        verify(evaluations, never()).receive(any(), any(), any());
    }

    @Test
    @DisplayName("Anonymous caller without identity headers receives 401 Unauthorized")
    void anonymousRequestIsUnauthorized() throws Exception {
        mockMvc.perform(post(aiEvaluationUrl())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload(80)))
                .andExpect(status().isUnauthorized());

        verify(evaluations, never()).receive(any(), any(), any());
    }

    @Test
    @DisplayName("Rejects payload missing mandatory source_event_id with 400 Bad Request")
    void rejectsMissingSourceEventId() throws Exception {
        String invalidBody = String.format("""
                {
                    "source_event_type": "TUTOR_RUBRIC_EVALUATION",
                    "course_cohort_id": "%s",
                    "learner_id": "%s",
                    "score_uso_ia": 75
                }
                """, COURSE_COHORT_ID, LEARNER_ID);

        mockMvc.perform(post(aiEvaluationUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "practical-challenge-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,practical-challenge.ai-evaluation.write")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verify(evaluations, never()).receive(any(), any(), any());
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 101, 200})
    @DisplayName("Rejects out-of-bounds ai score outside [0..100] with 400 Bad Request")
    void rejectsOutOfBoundsScore(int invalidScore) throws Exception {
        mockMvc.perform(post(aiEvaluationUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "practical-challenge-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,practical-challenge.ai-evaluation.write")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload(invalidScore)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verify(evaluations, never()).receive(any(), any(), any());
    }

    @Test
    @DisplayName("Maps AttemptNotFoundException to RFC 9457 404 Not Found problem detail")
    void mapsAttemptNotFoundTo404() throws Exception {
        doThrow(new AttemptNotFoundException(ATTEMPT_ID))
                .when(evaluations).receive(any(), any(), any());

        mockMvc.perform(post(aiEvaluationUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "practical-challenge-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,practical-challenge.ai-evaluation.write")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload(90)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    @DisplayName("Maps AttemptResultConflictException to RFC 9457 409 Conflict problem detail")
    void mapsAttemptResultConflictTo409() throws Exception {
        doThrow(new AttemptResultConflictException("Attempt already finalized"))
                .when(evaluations).receive(any(), any(), any());

        mockMvc.perform(post(aiEvaluationUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "practical-challenge-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,practical-challenge.ai-evaluation.write")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload(90)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    @DisplayName("Maps ValidationException to RFC 9457 400 Bad Request problem detail")
    void mapsValidationExceptionTo400() throws Exception {
        doThrow(ValidationException.invalidValue("Inconsistent payload", null, null))
                .when(evaluations).receive(any(), any(), any());

        mockMvc.perform(post(aiEvaluationUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "practical-challenge-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS,practical-challenge.ai-evaluation.write")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload(90)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    private String validPayload(int score) {
        return String.format("""
                {
                    "source_event_id": "%s",
                    "source_event_type": "TUTOR_RUBRIC_EVALUATION",
                    "course_cohort_id": "%s",
                    "learner_id": "%s",
                    "score_uso_ia": %d
                }
                """, SOURCE_EVENT_ID, COURSE_COHORT_ID, LEARNER_ID, score);
    }

    private String aiEvaluationUrl() {
        return privatePath + "/attempts/" + ATTEMPT_ID + "/ai-evaluation";
    }
}
