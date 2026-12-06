package ar.edu.utn.frc.tup.p4.assessment.review.web;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptReviewPackageService;
import ar.edu.utn.frc.tup.p4.assessment.review.application.IssuedReviewSession;
import ar.edu.utn.frc.tup.p4.assessment.review.application.ReviewSessionService;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.ReviewMode;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewNotAvailableException;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewPackageResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewSessionStatusResponse;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The teacher routes of the review package and the review code, with the real cohort policy. */
@WebMvcTest({ReviewPackageController.class, ReviewSessionController.class})
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({AuthzProperties.class, ReviewExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class,
        EvidenceAccessPolicy.class, TeachingCourseAccessPolicy.class})
class ReviewPackageControllerTest {

    private static final String ATTEMPT = "attempt-1";
    private static final String PATH = "/api/practical-challenge/attempts/" + ATTEMPT;
    private static final String CODE = "7KQX-M2XP";

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private AttemptReviewPackageService packages;
    @MockitoBean
    private ReviewSessionService sessions;
    @MockitoBean
    private ReviewLaunchCommandFactory commands;
    @MockitoBean
    private AttemptJpaRepository attempts;
    @MockitoBean
    private TeachingMembershipPort memberships;

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @BeforeEach
    void attemptExists() {
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(AttemptEntity.builder()
                .id(ATTEMPT).studentId("student-1").courseCohortId("cohort-1").build()));
    }

    @Test
    void anAssignedTeacherReadsThePackageInSnakeCase() throws Exception {
        assignedProfessor();
        when(packages.packageOf(ATTEMPT)).thenReturn(new ReviewPackageResponse(ATTEMPT, "student-1", null, "001", 2,
                "challenge-1", null, "a".repeat(40), Instant.EPOCH, ReviewMode.PREVIEW_FRONT, true, true,
                new ReviewPackageResponse.Tests(3, 2, 1, 0)));

        mvc.perform(get(PATH + "/review-package").headers(identity("PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(ATTEMPT))
                .andExpect(jsonPath("$.submitted_sha").value("a".repeat(40)))
                .andExpect(jsonPath("$.review_mode").value("PREVIEW_FRONT"))
                .andExpect(jsonPath("$.tests.passed").value(2));
    }

    @Test
    void anUnassignedProfessorCannotReadThePackage() throws Exception {
        mvc.perform(get(PATH + "/review-package").headers(identity("PROFESSOR")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(packages);
    }

    @Test
    void aStudentCannotReadThePackage() throws Exception {
        mvc.perform(get(PATH + "/review-package").headers(identity("STUDENT")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(packages);
    }

    @Test
    void anAssignedTeacherIssuesACodeWithItsCommands() throws Exception {
        assignedProfessor();
        when(sessions.issue(ATTEMPT, "professor-1")).thenReturn(new IssuedReviewSession(CODE, Instant.EPOCH,
                "tpi-assessment://review?code=" + CODE + "&ticket=ticket", "ticket"));
        when(commands.windowsCommand()).thenReturn(Optional.of("irm 'url' | iex"));
        when(commands.unixCommand()).thenReturn(Optional.of("curl 'url' | sh"));
        when(sessions.response(any(), any(), any())).thenReturn(new ar.edu.utn.frc.tup.p4.assessment.review.web.dto
                .ReviewSessionResponse(CODE, Instant.EPOCH, "tpi-assessment://review?code=" + CODE + "&ticket=ticket",
                        "ticket", null, "irm 'url' | iex", "curl 'url' | sh"));

        mvc.perform(post(PATH + "/review-sessions").headers(identity("PROFESSOR")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value(CODE))
                .andExpect(jsonPath("$.launch_uri").value("tpi-assessment://review?code=" + CODE + "&ticket=ticket"))
                .andExpect(jsonPath("$.review_ticket").value("ticket"))
                .andExpect(jsonPath("$.windows_launch_command").value("irm 'url' | iex"))
                .andExpect(jsonPath("$.unix_launch_command").value("curl 'url' | sh"));
    }

    @Test
    void anAssignedTeacherReadsTheLiveDesktopSession() throws Exception {
        assignedProfessor();
        when(sessions.activeStatus(ATTEMPT, "professor-1")).thenReturn(new ReviewSessionStatusResponse(true,
                Instant.parse("2026-10-21T15:00:00Z"), Instant.parse("2026-10-21T14:45:00Z"), false,
                Instant.parse("2026-10-21T17:00:00Z")));

        mvc.perform(get(PATH + "/review-sessions/current").headers(identity("PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.expires_at").value("2026-10-21T15:00:00Z"))
                .andExpect(jsonPath("$.can_extend").value(false));
    }

    @Test
    void anAssignedTeacherExtendsTheLiveDesktopSession() throws Exception {
        assignedProfessor();
        when(sessions.extendActive(ATTEMPT, "professor-1")).thenReturn(new ReviewSessionStatusResponse(true,
                Instant.parse("2026-10-21T16:00:00Z"), Instant.parse("2026-10-21T15:45:00Z"), false,
                Instant.parse("2026-10-21T17:00:00Z")));

        mvc.perform(post(PATH + "/review-sessions/extend").headers(identity("PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expires_at").value("2026-10-21T16:00:00Z"));
    }

    @Test
    void anUnassignedProfessorCannotReadOrExtendTheDesktopSession() throws Exception {
        mvc.perform(get(PATH + "/review-sessions/current").headers(identity("PROFESSOR")))
                .andExpect(status().isForbidden());
        mvc.perform(post(PATH + "/review-sessions/extend").headers(identity("PROFESSOR")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(sessions);
    }

    @Test
    void aDeliveryThatCannotRunInDesktopAnswersConflict() throws Exception {
        assignedProfessor();
        when(sessions.issue(ATTEMPT, "professor-1"))
                .thenThrow(new ReviewNotAvailableException("This delivery cannot run in the desktop reviewer mode."));

        mvc.perform(post(PATH + "/review-sessions").headers(identity("PROFESSOR")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").exists());
    }

    private void assignedProfessor() {
        when(memberships.teachingMembershipOf("cohort-1", "professor-1")).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership("cohort-1", "professor-1",
                        TeachingMembershipPort.TeachingRole.PROFESSOR)));
    }

    private static HttpHeaders identity(String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Principal-Type", "user");
        headers.set("X-User-Id", "professor-1");
        headers.set("X-User-Roles", role);
        headers.set("X-Organization-Id", "7e570000-0000-4000-8000-000000000001");
        return headers;
    }
}
