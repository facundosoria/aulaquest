package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.dtos.AttemptDetailResponse;
import ar.edu.utn.frc.tup.p4.dtos.AttemptFinalizedResponse;
import ar.edu.utn.frc.tup.p4.dtos.AttemptProvisioningStatusResponse;
import ar.edu.utn.frc.tup.p4.dtos.AttemptResponse;
import ar.edu.utn.frc.tup.p4.enums.ResolutionMode;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeExceptionHandler;
import ar.edu.utn.frc.tup.p4.services.AttemptService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AttemptQueryController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({PracticalChallengeExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class})
class AttemptQueryControllerTest {

    private static final String PATH = "/api/practical-challenge/attempts";

    private static final String ORGANIZATION_ID = "7e570000-0000-4000-8000-000000000001";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AttemptService service;

    /**
     * Boot 4 web slice has no security wiring: this brings it in so the
     * gateway filter runs and the caller id reaches the controller.
     */
    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void aStudentListsOnlyTheirOwnAttempts() throws Exception {
        when(service.findAll("caller-1", true, false)).thenReturn(List.of(new AttemptResponse(
                "attempt-1",
                "challenge-1",
                "Add two numbers",
                Instant.parse("2026-09-17T12:00:00Z"),
                "STARTED",
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                null,
                null,
                "challenge-1"
        )));

        mockMvc.perform(get(PATH).headers(caller()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("STARTED"));
    }

    @Test
    void aProfessorListsEveryAttempt() throws Exception {
        when(service.findAll("teacher-1", false, false)).thenReturn(List.of(new AttemptResponse(
                "attempt-1",
                "challenge-1",
                "Add two numbers",
                Instant.parse("2026-09-17T12:00:00Z"),
                "STARTED",
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                null,
                null,
                "challenge-1"
        )));

        mockMvc.perform(get(PATH).headers(professor("teacher-1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("STARTED"));
    }

    @Test
    void aStudentWhoIsAlsoAProfessorListsEveryAttempt() throws Exception {
        when(service.findAll("dual-role-1", false, false)).thenReturn(List.of(new AttemptResponse(
                "attempt-1",
                "challenge-1",
                "Add two numbers",
                Instant.parse("2026-09-17T12:00:00Z"),
                "STARTED",
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                null,
                null,
                "challenge-1"
        )));

        mockMvc.perform(get(PATH).headers(dualRole("dual-role-1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("STARTED"));
    }

    @Test
    void returnsAttemptDetail() throws Exception {
        when(service.findById("attempt-1", "caller-1", true, false)).thenReturn(new AttemptDetailResponse(
                "attempt-1",
                "challenge-1",
                "Add two numbers",
                "Read two numbers and print their sum.",
                "https://git.test/org/challenge-1-template",
                "abc123",
                "STARTED",
                Instant.parse("2026-09-17T12:00:00Z"),
                "challenge-1",
                true,
                "def456",
                null,
                ResolutionMode.WORKSPACE, null
        ));

        mockMvc.perform(get(PATH + "/attempt-1").headers(caller()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.challenge_repository_url").value("https://git.test/org/challenge-1-template"))
                .andExpect(jsonPath("$.statement_frozen").value(true))
                .andExpect(jsonPath("$.statement_challenge_sha").value("def456"))
                .andExpect(jsonPath("$.resolution_mode").value("WORKSPACE"))
                .andExpect(jsonPath("$.mandatory_condition").doesNotExist())
                .andExpect(jsonPath("$.draftCode").doesNotExist());
    }

    @Test
    void exposesTheMandatoryConditionPinnedToABugFixingAttempt() throws Exception {
        when(service.findById("attempt-1", "caller-1", true, false)).thenReturn(new AttemptDetailResponse(
                "attempt-1", "challenge-1", "Fix the bug", "Statement", null, null, "STARTED",
                Instant.parse("2026-09-17T12:00:00Z"), "challenge-1", false, null,
                new ar.edu.utn.frc.tup.p4.dtos.MandatoryConditionView("BUG_FIXING", 1), ResolutionMode.INLINE, null));

        mockMvc.perform(get(PATH + "/attempt-1").headers(caller()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mandatory_condition.kind").value("BUG_FIXING"))
                .andExpect(jsonPath("$.mandatory_condition.rule_version").value(1));
    }

    @Test
    void returnsNotFoundWhenAttemptDoesNotExist() throws Exception {
        when(service.findById("does-not-exist", "caller-1", true, false))
                .thenThrow(new AttemptNotFoundException("does-not-exist"));

        mockMvc.perform(get(PATH + "/does-not-exist").headers(caller()))
                .andExpect(status().isNotFound());
    }

    @Test
    void returnsAccessDeniedForAForeignAttemptAndNotFoundForAnUnknownOne() throws Exception {
        when(service.findById("foreign", "caller-1", true, false))
                .thenThrow(new AssessmentAccessDeniedException());
        when(service.findById("missing", "caller-1", true, false))
                .thenThrow(new AttemptNotFoundException("missing"));

        mockMvc.perform(get(PATH + "/foreign").headers(caller()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
        mockMvc.perform(get(PATH + "/missing").headers(caller()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRACTICAL_ATTEMPT_NOT_FOUND"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/attempt-not-found"));
    }

    @Test
    void rejectsAProfessorWhoDoesNotTeachTheCourseWithAccessDenied() throws Exception {
        when(service.findById("attempt-1", "teacher-2", false, false))
                .thenThrow(new AssessmentAccessDeniedException());

        mockMvc.perform(get(PATH + "/attempt-1").headers(professor("teacher-2")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"));
    }

    @Test
    void letsAServiceCallerReadAnyAttempt() throws Exception {
        when(service.findById("attempt-1", "attempts-notifier-service", false, true))
                .thenReturn(new AttemptDetailResponse("attempt-1", "challenge-1", "Add two numbers", "Statement",
                        null, null, "STARTED", Instant.parse("2026-09-17T12:00:00Z"), "challenge-1",
                        false, null, null, ResolutionMode.WORKSPACE, null));

        mockMvc.perform(get(PATH + "/attempt-1").headers(service("MS")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("attempt-1"));
    }

    @Test
    void reportsTeachingMembershipUnavailableAsRetryable() throws Exception {
        when(service.findById("attempt-1", "teacher-1", false, false))
                .thenThrow(new ar.edu.utn.frc.tup.p4.assessment.access.domain.exception
                        .TeachingMembershipUnavailableException(new IllegalStateException("courses down")));

        mockMvc.perform(get(PATH + "/attempt-1").headers(professor("teacher-1")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/teaching-membership-unavailable"))
                .andExpect(jsonPath("$.params.dependency").value("courses"));
    }

    @Test
    void doesNotExposeAttemptCreationInQueryController() throws Exception {
        mockMvc.perform(post(PATH).headers(caller()))
                .andExpect(status().isMethodNotAllowed());
    }

    @Test
    void reportsAnAttemptAsFinalizedToTheCallingService() throws Exception {
        when(service.finalized("attempt-1")).thenReturn(new AttemptFinalizedResponse(
                "attempt-1", true, Instant.parse("2026-09-17T12:00:00Z")));

        mockMvc.perform(get(PATH + "/attempt-1/finalized").headers(service("MS")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value("attempt-1"))
                .andExpect(jsonPath("$.finalized").value(true))
                .andExpect(jsonPath("$.submission_datetime").exists());
    }

    @Test
    void returnsNotFoundWhenTheAttemptToCheckDoesNotExist() throws Exception {
        when(service.finalized("does-not-exist")).thenThrow(new AttemptNotFoundException("does-not-exist"));

        mockMvc.perform(get(PATH + "/does-not-exist/finalized").headers(service("MS")))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsCheckingFinalizationAsAPlainUser() throws Exception {
        mockMvc.perform(get(PATH + "/attempt-1/finalized").headers(caller()))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsCheckingFinalizationAsAServiceWithoutTheMsRole() throws Exception {
        mockMvc.perform(get(PATH + "/attempt-1/finalized").headers(service("other.scope")))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsCheckingFinalizationWithoutIdentity() throws Exception {
        mockMvc.perform(get(PATH + "/attempt-1/finalized"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void reportsTheProvisioningStatusToTheCallingService() throws Exception {
        when(service.provisioningStatus("attempt-1")).thenReturn(AttemptProvisioningStatusResponse.builder()
                .attemptId("attempt-1")
                .studentId("student-1")
                .courseId("course-1")
                .repositoryUrl("https://git.test/org/student-repository")
                .versionCommitSha("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
                .requestedCourseId("requested-course-1")
                .requestedTemplateCommitSha("requested-sha-1")
                .workspaceReady(true)
                .build());

        mockMvc.perform(get(PATH + "/attempt-1/provisioning-status").headers(service("MS")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value("attempt-1"))
                .andExpect(jsonPath("$.student_id").value("student-1"))
                .andExpect(jsonPath("$.course_id").value("course-1"))
                .andExpect(jsonPath("$.version_commit_sha").value("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"))
                .andExpect(jsonPath("$.requested_course_id").value("requested-course-1"))
                .andExpect(jsonPath("$.requested_template_commit_sha").value("requested-sha-1"))
                .andExpect(jsonPath("$.workspace_ready").value(true));
    }

    @Test
    void returnsNotFoundWhenTheAttemptToCheckProvisioningStatusDoesNotExist() throws Exception {
        when(service.provisioningStatus("does-not-exist")).thenThrow(new AttemptNotFoundException("does-not-exist"));

        mockMvc.perform(get(PATH + "/does-not-exist/provisioning-status").headers(service("MS")))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsCheckingProvisioningStatusAsAPlainUser() throws Exception {
        mockMvc.perform(get(PATH + "/attempt-1/provisioning-status").headers(caller()))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsCheckingProvisioningStatusAsAServiceWithoutTheMsRole() throws Exception {
        mockMvc.perform(get(PATH + "/attempt-1/provisioning-status").headers(service("other.scope")))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsCheckingProvisioningStatusWithoutIdentity() throws Exception {
        mockMvc.perform(get(PATH + "/attempt-1/provisioning-status"))
                .andExpect(status().isUnauthorized());
    }

    private HttpHeaders caller() {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, "caller-1");
        headers.add(IdentityHeaders.USER_ROLES, "STUDENT");
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);
        return headers;
    }

    private HttpHeaders professor(String userId) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.USER_ROLES, "PROFESSOR");
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);
        return headers;
    }

    private HttpHeaders dualRole(String userId) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.USER_ROLES, "STUDENT,PROFESSOR");
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);
        return headers;
    }

    private HttpHeaders service(String scopes) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "service");
        headers.add(IdentityHeaders.SERVICE_ID, "attempts-notifier-service");
        headers.add(IdentityHeaders.SERVICE_SCOPES, "MS".equals(scopes)
                ? "MS,practical-challenge.ping.read" : scopes);
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);
        return headers;
    }
}
