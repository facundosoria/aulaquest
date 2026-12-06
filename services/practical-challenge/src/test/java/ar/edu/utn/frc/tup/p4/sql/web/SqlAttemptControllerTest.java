package ar.edu.utn.frc.tup.p4.sql.web;

import static org.hamcrest.Matchers.endsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.UnsupportedLanguageException;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptConflictException;
import ar.edu.utn.frc.tup.p4.sql.application.SqlAttemptService;
import ar.edu.utn.frc.tup.p4.sql.application.SqlRateLimitedException;
import ar.edu.utn.frc.tup.p4.sql.application.SqlUnavailableException;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlKind;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlAttemptViewResponse;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@WebMvcTest(SqlAttemptController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({PracticalChallengeExceptionHandler.class, SqlExceptionHandler.class, GlobalExceptionHandler.class,
        SecurityConfig.class, GatewayIdentityFilter.class, AuthzConfiguration.class})
class SqlAttemptControllerTest {

    private static final String PATH = "/api/practical-challenge/attempts/attempt-1/sql";

    private static final Instant NOW = Instant.parse("2026-10-22T12:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private SqlAttemptService service;

    /**
     * Boot 4 web slice has no security wiring: this brings it in so the gateway filter runs.
     */
    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    private static HttpHeaders caller(String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, "10000000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ROLES, role);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }

    @Test
    void readsTheExerciseWithSnakeCaseKeysAndNothingOfTheKey() throws Exception {
        when(service.view("attempt-1", "10000000-0000-4000-8000-000000000001")).thenReturn(new SqlAttemptViewResponse("attempt-1", "challenge-1",
                "Employees", "Write the query", SqlKind.QUERY, "CREATE TABLE t (a INT)",
                new SqlAttemptViewResponse.VisibleDataset("visible", "INSERT INTO t VALUES (1)"), java.util.List.of(), "SELECT ", "SELECT 1",
                2, NOW, "IN_PROGRESS", NOW, null, new SqlAttemptViewResponse.Limits(10_000, 200, 3000, 30)));

        mockMvc.perform(get(PATH).headers(caller("STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value("attempt-1"))
                .andExpect(jsonPath("$.kind").value("QUERY"))
                .andExpect(jsonPath("$.schema").value("CREATE TABLE t (a INT)"))
                .andExpect(jsonPath("$.visible_dataset.id").value("visible"))
                .andExpect(jsonPath("$.visible_dataset.seed").value("INSERT INTO t VALUES (1)"))
                .andExpect(jsonPath("$.starter").value("SELECT "))
                .andExpect(jsonPath("$.sql").value("SELECT 1"))
                .andExpect(jsonPath("$.revision").value(2))
                .andExpect(jsonPath("$.limits.max_script_chars").value(10_000))
                .andExpect(jsonPath("$.limits.runs_per_minute").value(30))
                .andExpect(jsonPath("$.reference").doesNotExist())
                .andExpect(jsonPath("$.verify_query").doesNotExist())
                .andExpect(jsonPath("$.datasets").doesNotExist());
    }

    @Test
    void runsAScriptAndReturnsTheRows() throws Exception {
        when(service.run(eq("attempt-1"), eq("10000000-0000-4000-8000-000000000001"), eq("SELECT a FROM t"))).thenReturn(new SqlRunResponse("OK",
                List.of("a"), List.of(List.of(new BigDecimal("1")), List.of(new BigDecimal("2"))), 2, false, 7, null));

        mockMvc.perform(post(PATH + "/run").headers(caller("STUDENT")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sql\":\"SELECT a FROM t\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.columns[0]").value("a"))
                .andExpect(jsonPath("$.rows[1][0]").value(2))
                .andExpect(jsonPath("$.row_count").value(2))
                .andExpect(jsonPath("$.truncated").value(false))
                .andExpect(jsonPath("$.duration_ms").value(7))
                .andExpect(jsonPath("$.error").doesNotExist());
    }

    @Test
    void aScriptThatFailsIsAnOkResponseWithTheError() throws Exception {
        when(service.run(any(), any(), any())).thenReturn(new SqlRunResponse("ERROR", null, null, null, null, 3,
                SqlRunResponse.RunError.of("SCRIPT_ERROR", "Table \"x\" not found",
                        new ar.edu.utn.frc.tup.p4.sql.domain.SqlError(
                                ar.edu.utn.frc.tup.p4.sql.domain.SqlErrorCode.TABLE_NOT_FOUND,
                                java.util.Map.of("name", "x"), null))));

        mockMvc.perform(post(PATH + "/run").headers(caller("STUDENT")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sql\":\"SELECT * FROM x\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ERROR"))
                .andExpect(jsonPath("$.error.kind").value("SCRIPT_ERROR"))
                .andExpect(jsonPath("$.error.code").value("TABLE_NOT_FOUND"))
                .andExpect(jsonPath("$.error.params.name").value("x"))
                .andExpect(jsonPath("$.error.position").doesNotExist())
                .andExpect(jsonPath("$.error.message").value("Table \"x\" not found"))
                .andExpect(jsonPath("$.columns").doesNotExist())
                .andExpect(jsonPath("$.rows").doesNotExist());
    }

    @Test
    void rejectsARequestWithoutScript() throws Exception {
        mockMvc.perform(post(PATH + "/run").headers(caller("STUDENT")).contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void answers429WithTheWaitWhenTheStudentRunsTooOften() throws Exception {
        when(service.run(any(), any(), any())).thenThrow(new SqlRateLimitedException(
                "You can run at most 30 scripts per minute", 42));

        mockMvc.perform(post(PATH + "/run").headers(caller("STUDENT")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sql\":\"SELECT 1\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "42"))
                .andExpect(jsonPath("$.type").value(endsWith("sql-rate-limited")))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                .andExpect(jsonPath("$.retry_after_seconds").value(42));
    }

    @Test
    void answers503WhenThereIsNoCapacity() throws Exception {
        when(service.run(any(), any(), any())).thenThrow(new SqlUnavailableException("The service is busy"));

        mockMvc.perform(post(PATH + "/run").headers(caller("STUDENT")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sql\":\"SELECT 1\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "5"))
                .andExpect(jsonPath("$.type").value(endsWith("sql-busy")));
    }

    @Test
    void answers422WithTheExistingLanguageErrorWhileTheFlagIsOff() throws Exception {
        when(service.view("attempt-1", "10000000-0000-4000-8000-000000000001")).thenThrow(new UnsupportedLanguageException("SQL", List.of("JAVA"),
                "The SQL challenges are not enabled in this deployment"));

        mockMvc.perform(get(PATH).headers(caller("STUDENT")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value(endsWith("unsupported-language")))
                .andExpect(jsonPath("$.code").value("PRACTICAL_LANGUAGE_UNSUPPORTED"));
    }

    @Test
    void keepsTheInlineConflicts() throws Exception {
        when(service.run(any(), any(), any())).thenThrow(new InlineAttemptConflictException(
                PracticalErrorCode.PRACTICAL_INLINE_ATTEMPT_FROZEN, "Already submitted"))
                .thenThrow(new InlineAttemptConflictException(PracticalErrorCode.PRACTICAL_INLINE_DEADLINE_PASSED,
                        "Deadline passed"));

        mockMvc.perform(post(PATH + "/run").headers(caller("STUDENT")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sql\":\"SELECT 1\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(endsWith("attempt-frozen")));
        mockMvc.perform(post(PATH + "/run").headers(caller("STUDENT")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sql\":\"SELECT 1\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(endsWith("deadline-passed")));
    }

    @Test
    void onlyAStudentReadsOrTriesTheExercise() throws Exception {
        mockMvc.perform(get(PATH).headers(caller("PROFESSOR"))).andExpect(status().isForbidden());
        mockMvc.perform(post(PATH + "/run").headers(caller("PROFESSOR")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sql\":\"SELECT 1\"}"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }
}
