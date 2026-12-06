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
import ar.edu.utn.frc.tup.p4.attempts.service.ManualGradingService;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptResultConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Verifies manual grading HTTP authorization, score validation bounds, and RFC 9457 error mappings. */
@SpringBootTest
@AutoConfigureMockMvc
@SuppressWarnings("PMD.CommentSize")
class ManualGradingControllerTest {

    private static final UUID PROFESSOR_ID = UUID.randomUUID();
    private static final UUID ADMIN_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID ATTEMPT_ID = UUID.randomUUID();

    @Autowired
    private MockMvc mockMvc;

    @Value("${app.api.private-path}")
    private String privatePath;

    @MockitoBean
    private ManualGradingService manualGradingService;

    @Test
    @DisplayName("Assigned professor can record valid manual grade and receive 200 OK")
    void professorCanRecordManualGrade() throws Exception {
        mockMvc.perform(post(gradeUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":85.50}"))
                .andExpect(status().isOk());

        verify(manualGradingService).grade(
                eq(CHALLENGE_ID), eq(ATTEMPT_ID), eq(new BigDecimal("85.50")), eq(PROFESSOR_ID), eq(false), any());
    }

    @Test
    @DisplayName("Administrator can record manual grade across courses and receives 200 OK")
    void adminCanRecordManualGrade() throws Exception {
        mockMvc.perform(post(gradeUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, ADMIN_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":90.00}"))
                .andExpect(status().isOk());

        verify(manualGradingService).grade(
                eq(CHALLENGE_ID), eq(ATTEMPT_ID), eq(new BigDecimal("90.00")), eq(ADMIN_ID), eq(true), any());
    }

    @Test
    @DisplayName("Student role is strictly forbidden from recording a manual grade")
    void studentIsForbiddenFromGrading() throws Exception {
        mockMvc.perform(post(gradeUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":100.00}"))
                .andExpect(status().isForbidden());

        verify(manualGradingService, never()).grade(any(), any(), any(), any(), anyBoolean(), any());
    }

    @Test
    @DisplayName("Anonymous caller without identity headers receives 401 Unauthorized")
    void anonymousRequestIsUnauthorized() throws Exception {
        mockMvc.perform(post(gradeUrl())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":70.00}"))
                .andExpect(status().isUnauthorized());

        verify(manualGradingService, never()).grade(any(), any(), any(), any(), anyBoolean(), any());
    }

    @Test
    @DisplayName("Rejects negative score with 400 Bad Request")
    void rejectsNegativeScore() throws Exception {
        mockMvc.perform(post(gradeUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":-1.00}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verify(manualGradingService, never()).grade(any(), any(), any(), any(), anyBoolean(), any());
    }

    @Test
    @DisplayName("Rejects score exceeding upper bound of 1000 with 400 Bad Request")
    void rejectsScoreAboveMaximum() throws Exception {
        mockMvc.perform(post(gradeUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":1001.00}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verify(manualGradingService, never()).grade(any(), any(), any(), any(), anyBoolean(), any());
    }

    @Test
    @DisplayName("Rejects payload with missing score field with 400 Bad Request")
    void rejectsMissingScore() throws Exception {
        mockMvc.perform(post(gradeUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verify(manualGradingService, never()).grade(any(), any(), any(), any(), anyBoolean(), any());
    }

    @Test
    @DisplayName("Maps AttemptNotFoundException to RFC 9457 404 Not Found problem detail")
    void mapsAttemptNotFoundTo404() throws Exception {
        doThrow(new AttemptNotFoundException(ATTEMPT_ID))
                .when(manualGradingService).grade(any(), any(), any(), any(), anyBoolean(), any());

        mockMvc.perform(post(gradeUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":50.00}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    @DisplayName("Maps AttemptResultConflictException to RFC 9457 409 Conflict problem detail")
    void mapsConflictTo409() throws Exception {
        doThrow(new AttemptResultConflictException("Attempt is already closed"))
                .when(manualGradingService).grade(any(), any(), any(), any(), anyBoolean(), any());

        mockMvc.perform(post(gradeUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":50.00}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    @DisplayName("Maps CourseAccessDeniedException to RFC 9457 403 Forbidden problem detail")
    void mapsCourseAccessDeniedTo403() throws Exception {
        doThrow(new CourseAccessDeniedException("Professor is not assigned to course"))
                .when(manualGradingService).grade(any(), any(), any(), any(), anyBoolean(), any());

        mockMvc.perform(post(gradeUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":50.00}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    @DisplayName("Rejects student principal with 403 Forbidden even with an empty payload body")
    void rejectsStudentWithEmptyPayloadAsForbidden() throws Exception {
        mockMvc.perform(post(gradeUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, UUID.randomUUID().toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());

        verify(manualGradingService, never()).grade(any(), any(), any(), any(), anyBoolean(), any());
    }

    private String gradeUrl() {
        return privatePath + "/challenges/" + CHALLENGE_ID + "/intentos/" + ATTEMPT_ID + "/calificacion";
    }

    private static boolean anyBoolean() {
        return org.mockito.ArgumentMatchers.anyBoolean();
    }
}
