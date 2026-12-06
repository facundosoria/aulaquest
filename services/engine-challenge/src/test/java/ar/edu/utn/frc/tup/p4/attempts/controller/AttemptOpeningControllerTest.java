package ar.edu.utn.frc.tup.p4.attempts.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptOpeningService;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProblemException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Verifies that the opening endpoint forwards a validated Tema 05 problem unchanged. */
@SpringBootTest
@AutoConfigureMockMvc
@SuppressWarnings("PMD.CommentSize")
class AttemptOpeningControllerTest {

    private static final UUID STUDENT = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID CHALLENGE = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID COURSE = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID NODE = UUID.fromString("44444444-4444-4444-4444-444444444444");

    @Autowired
    private MockMvc http;

    @Value("${app.api.private-path}")
    private String privatePath;

    @MockitoBean
    private AttemptOpeningService attempts;

    @Test
    @DisplayName("Emits the Tema 05 student Git problem with its original members")
    void forwardsTheStudentGitProblem() throws Exception {
        when(attempts.start(eq(STUDENT), eq(TestOrganizations.TEST_ORGANIZATION), eq(CHALLENGE), any())).thenThrow(studentGitProblem());

        http.perform(post(privatePath + "/challenges/" + CHALLENGE + "/intentos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .content("{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                                + "\",\"attempt_type\":\"NORMAL\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/student-git-not-configured"))
                .andExpect(jsonPath("$.title").value("Unprocessable Entity"))
                .andExpect(jsonPath("$.error").value("Unprocessable Entity"))
                .andExpect(jsonPath("$.message")
                        .value("The student has no Git account configured for the course provider"))
                .andExpect(jsonPath("$.detail")
                        .value("The student has no Git account configured for the course provider"))
                .andExpect(jsonPath("$.instance").value("/api/practical-challenge/attempts"))
                .andExpect(jsonPath("$.code").value("PRACTICAL_STUDENT_GIT_NOT_CONFIGURED"))
                .andExpect(jsonPath("$.params.provider").value("github"))
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.timestamp").value("2026-10-21T10:48:31Z"));
    }

    @Test
    @DisplayName("Emits the Tema 05 dependency problem with its own code, params and Retry-After")
    void forwardsTheDependencyProblem() throws Exception {
        when(attempts.start(eq(STUDENT), eq(TestOrganizations.TEST_ORGANIZATION), eq(CHALLENGE), any())).thenThrow(identityProblem());

        http.perform(post(privatePath + "/challenges/" + CHALLENGE + "/intentos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .content("{\"course_id\":\"" + COURSE + "\",\"node_id\":\"" + NODE
                                + "\",\"attempt_type\":\"NORMAL\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("Retry-After", "12"))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/identity-unavailable"))
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.params.dependency").value("identity"))
                .andExpect(jsonPath("$.error").value("Service Unavailable"))
                .andExpect(jsonPath("$.message").value("The student identity could not be resolved"))
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    private static PracticalAttemptProblemException identityProblem() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "The student identity could not be resolved");
        problem.setType(URI.create("https://tpi.utn.frc/errors/identity-unavailable"));
        problem.setTitle("Service Unavailable");
        problem.setInstance(URI.create("/api/practical-challenge/attempts"));
        problem.setProperty("code", "SERVICE_UNAVAILABLE");
        problem.setProperty("params", Map.of("dependency", "identity"));
        problem.setProperty("error", "Service Unavailable");
        problem.setProperty("message", "The student identity could not be resolved");
        problem.setProperty("errors", List.of());
        problem.setProperty("timestamp", "2026-10-21T10:48:30Z");
        return new PracticalAttemptProblemException(HttpStatus.SERVICE_UNAVAILABLE, problem, "12", null);
    }

    private static PracticalAttemptProblemException studentGitProblem() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY,
                "The student has no Git account configured for the course provider");
        problem.setType(URI.create("https://tpi.utn.frc/errors/student-git-not-configured"));
        problem.setTitle("Unprocessable Entity");
        problem.setInstance(URI.create("/api/practical-challenge/attempts"));
        problem.setProperty("code", "PRACTICAL_STUDENT_GIT_NOT_CONFIGURED");
        problem.setProperty("params", Map.of("provider", "github"));
        problem.setProperty("error", "Unprocessable Entity");
        problem.setProperty("message",
                "The student has no Git account configured for the course provider");
        problem.setProperty("errors", List.of());
        problem.setProperty("timestamp", "2026-10-21T10:48:31Z");
        return new PracticalAttemptProblemException(HttpStatus.BAD_GATEWAY, problem, null, null);
    }
}
