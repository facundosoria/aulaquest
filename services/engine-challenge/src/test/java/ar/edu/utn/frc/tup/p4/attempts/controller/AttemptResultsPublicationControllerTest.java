package ar.edu.utn.frc.tup.p4.attempts.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptResultsPublicationService;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptReversalRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.PublishAttemptResultsRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.PublishAttemptResultsResponse;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseNotFoundException;
import java.time.Instant;
import java.util.List;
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

/** Verifies manual results publication HTTP authorization, validation, wire names and errors (#614). */
@SpringBootTest
@AutoConfigureMockMvc
class AttemptResultsPublicationControllerTest {

    private static final UUID PROFESSOR_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final UUID NODE_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final Instant PUBLISHED_AT = Instant.parse("2026-11-23T12:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Value("${app.api.private-path}")
    private String privatePath;

    @MockitoBean
    private AttemptResultsPublicationService publicationService;

    @Test
    @DisplayName("Professor publishes results and receives the snake_case response")
    void professorPublishesResultsInSnakeCase() throws Exception {
        when(publicationService.publish(
                eq(new CurrentUser(PROFESSOR_ID, false, TestOrganizations.TEST_ORGANIZATION)),
                eq(List.of("ROLE_PROFESSOR")), eq(COURSE_ID), eq(NODE_ID), eq(CHALLENGE_ID),
                eq(new PublishAttemptResultsRequest(STUDENT_ID, "Early release"))))
                .thenReturn(new PublishAttemptResultsResponse(
                        COURSE_ID, NODE_ID, CHALLENGE_ID, STUDENT_ID, 3, PUBLISHED_AT));

        mockMvc.perform(post(url())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"student_id\":\"" + STUDENT_ID + "\",\"reason\":\"Early release\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course_id").value(COURSE_ID.toString()))
                .andExpect(jsonPath("$.node_id").value(NODE_ID.toString()))
                .andExpect(jsonPath("$.challenge_id").value(CHALLENGE_ID.toString()))
                .andExpect(jsonPath("$.student_id").value(STUDENT_ID.toString()))
                .andExpect(jsonPath("$.published_attempts").value(3))
                .andExpect(jsonPath("$.published_at").value(PUBLISHED_AT.toString()))
                .andExpect(jsonPath("$.publishedAttempts").doesNotExist())
                .andExpect(jsonPath("$.publishedAt").doesNotExist());
    }

    @Test
    @DisplayName("Professor from another course receives 403 Forbidden")
    void professorOfAnotherCourseIsForbidden() throws Exception {
        when(publicationService.publish(any(), any(), any(), any(), any(), any()))
                .thenThrow(new CourseAccessDeniedException("Professor is not assigned to the requested course"));

        mockMvc.perform(post(url())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Student without permission receives 403 Forbidden without invoking the service")
    void studentWithoutPermissionIsForbidden() throws Exception {
        mockMvc.perform(post(url())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());

        verify(publicationService, never()).publish(any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Oversized reason is rejected with 400 Bad Request")
    void rejectsOversizedReason() throws Exception {
        String tooLong = "x".repeat(AttemptReversalRequest.REASON_MAX_LENGTH + 1);

        mockMvc.perform(post(url())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"" + tooLong + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verify(publicationService, never()).publish(any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Foreign organization course maps to 404 Not Found")
    void foreignOrganizationMapsTo404() throws Exception {
        when(publicationService.publish(any(), any(), any(), any(), any(), any()))
                .thenThrow(new CourseNotFoundException("Course does not exist in the requester's organization"));

        mockMvc.perform(post(url())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotFound());
    }

    private String url() {
        return privatePath + "/courses/" + COURSE_ID + "/nodes/" + NODE_ID
                + "/challenges/" + CHALLENGE_ID + "/results-publication";
    }
}
