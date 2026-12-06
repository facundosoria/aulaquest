package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.dtos.SubmitResponse;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeExceptionHandler;
import ar.edu.utn.frc.tup.p4.services.SubmitService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOwnerMismatchException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(SubmitController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({PracticalChallengeExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class})
class SubmitControllerTest {

    private static final String PATH = "/api/practical-challenge/attempts";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private SubmitService service;

    /**
     * Boot 4 web slice has no security wiring: this brings it in so the
     * gateway filter runs and the caller id reaches the controller.
     */
    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void submitsTheAttempt() throws Exception {
        List<WorkspaceFile> expectedFiles = List.of(new WorkspaceFile("Solution.java", "public class Solution {}"));
        when(service.submit(eq("attempt-1"), eq("caller-1"), eq(expectedFiles)))
                .thenReturn(new SubmitResponse("attempt-1", EngineResultStatus.PARTIAL_PENDING, "sha-1", "attempt-1",
                        Instant.parse("2026-09-17T12:00:00Z")));

        mockMvc.perform(post(PATH + "/attempt-1/submit")
                        .headers(caller())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"files\":[{\"path\":\"Solution.java\",\"content\":\"public class Solution {}\"}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIAL_PENDING"))
                .andExpect(jsonPath("$.commit_sha").value("sha-1"));
    }

    @Test
    void returnsNotFoundWhenAttemptDoesNotExist() throws Exception {
        when(service.submit(eq("does-not-exist"), eq("caller-1"), anyList()))
                .thenThrow(new AttemptNotFoundException("does-not-exist"));

        mockMvc.perform(post(PATH + "/does-not-exist/submit")
                        .headers(caller())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"files\":[{\"path\":\"Solution.java\",\"content\":\"code\"}]}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/attempt-not-found"));
    }

    @Test
    void returnsConflictWhenTheAttemptWasAlreadySubmitted() throws Exception {
        when(service.submit(eq("attempt-1"), eq("caller-1"), anyList()))
                .thenThrow(new RepositoryConflictException("The attempt attempt-1 was already submitted"));

        mockMvc.perform(post(PATH + "/attempt-1/submit")
                        .headers(caller())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"files\":[{\"path\":\"Solution.java\",\"content\":\"code\"}]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/repository-conflict"));
    }

    @Test
    void returnsForbiddenWhenTheCallerIsNotTheOwner() throws Exception {
        when(service.submit(eq("attempt-1"), eq("caller-1"), anyList()))
                .thenThrow(new AttemptOwnerMismatchException("The caller is not the owner of attempt: attempt-1"));

        mockMvc.perform(post(PATH + "/attempt-1/submit")
                        .headers(caller())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"files\":[{\"path\":\"Solution.java\",\"content\":\"code\"}]}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/attempt-owner-mismatch"));
    }

    @Test
    void rejectsAnEmptyFileList() throws Exception {
        mockMvc.perform(post(PATH + "/attempt-1/submit")
                        .headers(caller())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"files\":[]}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void rejectsAFileWithAParentTraversal() throws Exception {
        mockMvc.perform(post(PATH + "/attempt-1/submit")
                        .headers(caller())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"files\":[{\"path\":\"../../etc/passwd\",\"content\":\"code\"}]}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void rejectsAnAbsoluteFilePath() throws Exception {
        mockMvc.perform(post(PATH + "/attempt-1/submit")
                        .headers(caller())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"files\":[{\"path\":\"/etc/passwd\",\"content\":\"code\"}]}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    private HttpHeaders caller() {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, "caller-1");
        headers.add(IdentityHeaders.USER_ROLES, "STUDENT");
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }
}
