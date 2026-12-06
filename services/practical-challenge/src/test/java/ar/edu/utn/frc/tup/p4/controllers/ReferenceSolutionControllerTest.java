package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.dtos.ReferenceSolutionRequest;
import ar.edu.utn.frc.tup.p4.dtos.ReferenceSolutionResponse;
import ar.edu.utn.frc.tup.p4.dtos.ReferenceSolutionRevisionResponse;
import ar.edu.utn.frc.tup.p4.exceptions.ReferenceSolutionException;
import ar.edu.utn.frc.tup.p4.exceptions.ReferenceSolutionExceptionHandler;
import ar.edu.utn.frc.tup.p4.services.ReferenceSolutionService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Private reference authoring web slice: professor-only access, browser
 * caching disabled and the content-free problem mapping.
 */
@WebMvcTest(ReferenceSolutionController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({ReferenceSolutionExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class,
        AuthzConfiguration.class})
class ReferenceSolutionControllerTest {

    private static final String CHALLENGE_ID = "challenge-1";
    private static final String CALLER_ID = "20000000-0000-4000-8000-000000000003";
    private static final String PATH = "/api/practical-challenge/challenges/" + CHALLENGE_ID + "/reference-solution";
    private static final String COMMIT_SHA = "0123456789abcdef0123456789abcdef01234567";
    private static final String STATEMENT_HASH = "a".repeat(64);
    private static final String CONTENT_HASH = "b".repeat(64);
    private static final String CONFIRM_BODY = "{\"content\":\"public int add(int a,int b){return a+b;}\","
            + "\"base_revision_id\":null,\"template_commit_sha\":\"" + COMMIT_SHA + "\","
            + "\"statement_hash\":\"" + STATEMENT_HASH + "\"}";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ReferenceSolutionService service;

    /** Boot 4 web slice has no security wiring; bring it in so the gateway filter runs. */
    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void readsThePrivateStateWithoutBrowserCaching() throws Exception {
        when(service.get(CHALLENGE_ID, CALLER_ID)).thenReturn(ready());

        mockMvc.perform(get(PATH).headers(professor()))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.state").value("READY"))
                .andExpect(jsonPath("$.template_commit_sha").value(COMMIT_SHA))
                .andExpect(jsonPath("$.revision.revision_number").value(1));
    }

    @Test
    void rejectsReadsFromNonProfessorRoles() throws Exception {
        mockMvc.perform(get(PATH).headers(user("10000000-0000-4000-8000-000000000001", "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsReadsWithoutGatewayIdentity() throws Exception {
        mockMvc.perform(get(PATH))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void reportsAMissingChallengeAsASafeProblem() throws Exception {
        when(service.get(CHALLENGE_ID, CALLER_ID)).thenThrow(
                new ReferenceSolutionException(HttpStatus.NOT_FOUND, "The challenge was not found"));

        mockMvc.perform(get(PATH).headers(professor()))
                .andExpect(status().isNotFound())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void confirmsARevisionWithCreatedAndNoStore() throws Exception {
        when(service.confirm(eq(CHALLENGE_ID), eq(CALLER_ID), any(ReferenceSolutionRequest.class)))
                .thenReturn(ready());

        mockMvc.perform(post(PATH + "/revisions").headers(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(CONFIRM_BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.revision.revision_number").value(1))
                .andExpect(jsonPath("$.revision.content").value("public int add(int a,int b){return a+b;}"));
    }

    @Test
    void rejectsBlankContentAsBadRequest() throws Exception {
        when(service.confirm(eq(CHALLENGE_ID), eq(CALLER_ID), any(ReferenceSolutionRequest.class)))
                .thenThrow(new ReferenceSolutionException(HttpStatus.BAD_REQUEST, "invalid"));

        mockMvc.perform(post(PATH + "/revisions").headers(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(CONFIRM_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void reportsAStaleRevisionAsConflict() throws Exception {
        when(service.confirm(eq(CHALLENGE_ID), eq(CALLER_ID), any(ReferenceSolutionRequest.class)))
                .thenThrow(new ReferenceSolutionException(HttpStatus.CONFLICT, "reload"));

        mockMvc.perform(post(PATH + "/revisions").headers(professor())
                        .contentType(MediaType.APPLICATION_JSON).content(CONFIRM_BODY))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsConfirmationsFromNonProfessorRoles() throws Exception {
        mockMvc.perform(post(PATH + "/revisions").headers(user("10000000-0000-4000-8000-000000000001", "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON).content(CONFIRM_BODY))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsConfirmationsWithoutGatewayIdentity() throws Exception {
        mockMvc.perform(post(PATH + "/revisions")
                        .contentType(MediaType.APPLICATION_JSON).content(CONFIRM_BODY))
                .andExpect(status().isUnauthorized());
    }

    private static ReferenceSolutionResponse ready() {
        return new ReferenceSolutionResponse("READY", COMMIT_SHA, STATEMENT_HASH,
                new ReferenceSolutionRevisionResponse(UUID.randomUUID(), 1,
                        "public int add(int a,int b){return a+b;}", CONTENT_HASH, COMMIT_SHA, STATEMENT_HASH,
                        CALLER_ID, Instant.parse("2026-10-01T12:00:00Z")));
    }

    private HttpHeaders professor() {
        return user(CALLER_ID, "PROFESSOR");
    }

    private HttpHeaders user(String id, String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, id);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ROLES, role);
        return headers;
    }
}
