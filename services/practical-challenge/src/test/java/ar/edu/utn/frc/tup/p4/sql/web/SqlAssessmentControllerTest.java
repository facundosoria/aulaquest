package ar.edu.utn.frc.tup.p4.sql.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptConflictException;
import ar.edu.utn.frc.tup.p4.sql.application.SqlRateLimitedException;
import ar.edu.utn.frc.tup.p4.sql.application.SqlUnavailableException;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlKind;
import ar.edu.utn.frc.tup.p4.sql.git.SqlGitAttemptService;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlAttemptViewResponse;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlGitAttemptViewResponse;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlRunResponse;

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
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@WebMvcTest(SqlAssessmentController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({PracticalChallengeExceptionHandler.class, SqlExceptionHandler.class, GlobalExceptionHandler.class,
        SecurityConfig.class, GatewayIdentityFilter.class})
class SqlAssessmentControllerTest {

    private static final String PATH = "/api/practical-challenge/assessment/attempts/attempt-1/sql";

    private static final Instant NOW = Instant.parse("2026-10-28T12:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private SqlGitAttemptService service;

    /**
     * Boot 4 web slice has no security wiring: this brings it in so the gateway filter runs.
     */
    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    private static HttpHeaders assessment() {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "assessment");
        headers.add(IdentityHeaders.ATTEMPT_ID, "attempt-1");
        headers.add(IdentityHeaders.ASSESSMENT_SCOPES, "assessment.git");
        return headers;
    }

    // Stands in for AssessmentGatewayIdentityFilter, which the slice does not load: it sets the session principal.
    private static RequestPostProcessor session() {
        return request -> {
            request.setAttribute(SessionPrincipal.ATTRIBUTE, new SessionPrincipal(UUID.randomUUID(), "attempt-1",
                    "student-1", "key", "public-key", Set.of()));
            return request;
        };
    }

    @Test
    void readsTheExerciseWithSnakeCaseKeysNoStoreAndNothingOfTheKey() throws Exception {
        when(service.view("attempt-1", "student-1")).thenReturn(new SqlGitAttemptViewResponse("attempt-1",
                "challenge-1", "Joins", "Join them", SqlKind.QUERY, "CREATE TABLE t (a INT)",
                new SqlAttemptViewResponse.VisibleDataset("visible", "INSERT INTO t VALUES (1)"), List.of(),
                "-- starter", "solution.sql", "GIT", "IN_PROGRESS", NOW, null,
                new SqlAttemptViewResponse.Limits(10_000, 200, 3000, 30), "h2-2.4.240-mssql-v1"));

        mockMvc.perform(get(PATH).headers(assessment()).with(session()))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(jsonPath("$.attempt_id").value("attempt-1"))
                .andExpect(jsonPath("$.answer_path").value("solution.sql"))
                .andExpect(jsonPath("$.answer_source").value("GIT"))
                .andExpect(jsonPath("$.engine_version").value("h2-2.4.240-mssql-v1"))
                .andExpect(jsonPath("$.visible_dataset.id").value("visible"))
                .andExpect(jsonPath("$.limits.max_script_chars").value(10_000))
                .andExpect(jsonPath("$", not(hasKey("sql"))))
                .andExpect(jsonPath("$", not(hasKey("revision"))))
                .andExpect(jsonPath("$", not(hasKey("reference"))))
                .andExpect(jsonPath("$", not(hasKey("hidden_datasets"))));
    }

    @Test
    void runsTheScriptOfTheEditorForTheStudentOfTheSession() throws Exception {
        when(service.run("attempt-1", "student-1", "select 1")).thenReturn(
                new SqlRunResponse(SqlRunResponse.ERROR, null, null, null, null, 4, null));

        mockMvc.perform(post(PATH + "/run").headers(assessment()).with(session())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"sql\":\"select 1\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(jsonPath("$.status").value("ERROR"))
                .andExpect(jsonPath("$.duration_ms").value(4));
    }

    @Test
    void refusesARunWithoutScript() throws Exception {
        mockMvc.perform(post(PATH + "/run").headers(assessment()).with(session())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void cancelIsAnIdempotentNoContent() throws Exception {
        mockMvc.perform(post(PATH + "/cancel").headers(assessment()).with(session()))
                .andExpect(status().isNoContent())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")));
        mockMvc.perform(post(PATH + "/cancel").headers(assessment()).with(session()))
                .andExpect(status().isNoContent());

        verify(service, org.mockito.Mockito.times(2)).cancel("attempt-1", "student-1");
    }

    @Test
    void aRouteWithoutAnyIdentityIsUnauthenticated() throws Exception {
        mockMvc.perform(post(PATH + "/run").contentType(MediaType.APPLICATION_JSON).content("{\"sql\":\"select 1\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tooManyRunsAnswer429WithRetryAfter() throws Exception {
        when(service.run(any(), any(), any())).thenThrow(new SqlRateLimitedException("slow down", 12));

        mockMvc.perform(post(PATH + "/run").headers(assessment()).with(session())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"sql\":\"select 1\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "12"));
    }

    @Test
    void noCapacityAnswers503ThatKeepsTheFile() throws Exception {
        when(service.run(any(), any(), any())).thenThrow(new SqlUnavailableException("busy"));

        mockMvc.perform(post(PATH + "/run").headers(assessment()).with(session())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"sql\":\"select 1\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));
    }

    @Test
    void anAttemptAnsweredInTheBrowserAnswers409() throws Exception {
        when(service.view(any(), any())).thenThrow(new InlineAttemptConflictException(
                PracticalErrorCode.PRACTICAL_ATTEMPT_NOT_INLINE, "keeps its answer in the browser"));

        mockMvc.perform(get(PATH).headers(assessment()).with(session()))
                .andExpect(status().isConflict());
    }
}
