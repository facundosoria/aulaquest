package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web;

import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.command.TeacherGitCloneCommandFactory;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.command.TeacherGitCloneCommandInput;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.IssuedTeacherGitBootstrap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitAuthorizationMetadata;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitBootstrapExchange;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitBootstrapInvalidException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitExchangeAttemptLimiter;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitExchangeRateLimitedException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitProfileValidationException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitSourceResolver;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialConfiguration;


import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP and security contract of the teacher Git authorization API and of the
 * one-use bootstrap exchange. The exchange is the only route that does not
 * read a gateway user identity: the bootstrap itself is the proof.
 */
@WebMvcTest(controllers = {TeacherGitAuthorizationController.class, TeacherGitBootstrapExchangeController.class})
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({SecurityConfig.class, GatewayIdentityFilter.class, AuthzConfiguration.class, TeacherGitCredentialConfiguration.class})
@TestPropertySource(properties = "app.teacher-git.base-url=https://practicos.example.test")
class TeacherGitAuthorizationControllerTest {

    private static final String PRIVATE = "/api/practical-challenge";

    private static final String BASE = "https://practicos.example.test";

    private static final String AUTHORIZATIONS = PRIVATE + "/challenges/challenge-1/git-local/authorizations";

    private static final String EXCHANGE = PRIVATE + "/git-local/bootstrap/exchange";

    private static final String CLONE_PATH = PRIVATE + "/challenges/challenge-1/git-local/repository.git";

    private static final String POWERSHELL_SCRIPT_URL = PRIVATE + "/public/teacher-git/clone.ps1";

    private static final String BASH_SCRIPT_URL = PRIVATE + "/public/teacher-git/clone.sh";

    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TeacherGitCredentialService service;

    @MockitoBean
    private TeacherGitCloneCommandFactory commandFactory;

    @MockitoBean
    private TeacherGitExchangeAttemptLimiter limiter;

    @MockitoBean
    private TeacherGitSourceResolver sourceResolver;

    @org.springframework.boot.test.context.TestConfiguration
    @org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void anUnusableCreationMemberIsA400ProblemInsteadOfA500() throws Exception {
        when(service.createBootstrap(eq("challenge-1"), eq("10000000-0000-4000-8000-000000000001"), any()))
                .thenThrow(new TeacherGitProfileValidationException("group_id", "the group is not available"));

        mockMvc.perform(post(AUTHORIZATIONS)
                        .headers(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"device_label\":\"Laptop\",\"group_id\":\"22222222-2222-4222-8222-222222222222\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("group_id"));
    }

    @Test
    void createReturnsTheOneUseBootstrapAndTheRenderedCommandWithoutLongLivedMaterial() throws Exception {
        UUID bootstrapId = UUID.randomUUID();
        when(service.createBootstrap(eq("challenge-1"), eq("10000000-0000-4000-8000-000000000001"), any()))
                .thenReturn(new IssuedTeacherGitBootstrap(bootstrapId, "one-use-code", "challenge-1",
                        "https://github.com/org/template", "template", NOW.plusSeconds(300)));
        when(commandFactory.build(any())).thenReturn("powershell -Command clones");
        when(commandFactory.buildBash(any())).thenReturn("bash -c clones");
        when(commandFactory.buildShort(any(), eq(BASE + POWERSHELL_SCRIPT_URL))).thenReturn("irm short | iex");
        when(commandFactory.buildShortBash(any(), eq(BASE + BASH_SCRIPT_URL))).thenReturn("curl short | bash");

        String body = mockMvc.perform(post(AUTHORIZATIONS)
                        .headers(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"device_label\":\"Laptop\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.bootstrap_code").value("one-use-code"))
                .andExpect(jsonPath("$.command").value("powershell -Command clones"))
                .andExpect(jsonPath("$.bash_command").value("bash -c clones"))
                .andExpect(jsonPath("$.short_command").value("irm short | iex"))
                .andExpect(jsonPath("$.short_bash_command").value("curl short | bash"))
                .andReturn().getResponse().getContentAsString();

        JsonNode response = JsonMapper.builder().build().readTree(body);
        assertThat(response.propertyNames()).containsExactlyInAnyOrder(
                "bootstrap_code", "clone_url", "exchange_url", "expires_at", "command", "bash_command",
                "short_command", "short_bash_command");
        assertThat(response.get("clone_url").asString()).isEqualTo(BASE + CLONE_PATH);
        assertThat(response.get("exchange_url").asString()).isEqualTo(BASE + EXCHANGE);
        assertThat(body).doesNotContain("bearer", "token_hash", "token");
        TeacherGitCloneCommandInput expectedInput = new TeacherGitCloneCommandInput("one-use-code",
                BASE + EXCHANGE, BASE + CLONE_PATH, "template", NOW.plusSeconds(300));
        verify(commandFactory).build(eq(expectedInput));
        verify(commandFactory).buildBash(eq(expectedInput));
        verify(commandFactory).buildShort(eq(expectedInput), eq(BASE + POWERSHELL_SCRIPT_URL));
        verify(commandFactory).buildShortBash(eq(expectedInput), eq(BASE + BASH_SCRIPT_URL));
    }

    @Test
    void createIgnoresForwardedHostHeadersAndUsesTheConfiguredOrigin() throws Exception {
        when(service.createBootstrap(eq("challenge-1"), eq("10000000-0000-4000-8000-000000000001"), any()))
                .thenReturn(new IssuedTeacherGitBootstrap(UUID.randomUUID(), "one-use-code", "challenge-1",
                        "https://github.com/org/template", "template", NOW.plusSeconds(300)));
        when(commandFactory.build(any())).thenReturn("command");
        when(commandFactory.buildBash(any())).thenReturn("bash command");

        mockMvc.perform(post(AUTHORIZATIONS)
                        .headers(professor())
                        .header(HttpHeaders.HOST, "attacker.example")
                        .header("X-Forwarded-Host", "attacker.example")
                        .header("X-Forwarded-Proto", "https")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"device_label\":\"Laptop\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.clone_url").value(BASE + CLONE_PATH))
                .andExpect(jsonPath("$.exchange_url").value(BASE + EXCHANGE))
                .andExpect(jsonPath("$.clone_url").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("attacker.example"))));
    }

    @Test
    void aReadOnlyTeacherIsForbiddenToIssueACredentialWithAProblemDetail() throws Exception {
        when(service.createBootstrap(eq("challenge-1"), any(), any()))
                .thenThrow(new ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException("challenge-1"));

        mockMvc.perform(post(AUTHORIZATIONS)
                        .headers(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"device_label\":\"Laptop\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.type").value(org.hamcrest.Matchers.endsWith(
                        ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.PRACTICAL_CHALLENGE_EDIT_FORBIDDEN
                                .legacySlug())));
    }

    @Test
    void aCallerWhoMayNotSeeTheChallengeGetsNotFoundForTheCredentialWithAProblemDetail() throws Exception {
        when(service.createBootstrap(eq("challenge-1"), any(), any()))
                .thenThrow(new ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException("challenge-1"));

        mockMvc.perform(post(AUTHORIZATIONS)
                        .headers(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"device_label\":\"Laptop\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void createRequiresTheProfessorRole() throws Exception {
        mockMvc.perform(post(AUTHORIZATIONS)
                        .headers(user("10000000-0000-4000-8000-000000000002", "STUDENT"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"device_label\":\"Laptop\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    void createRequiresAGatewayIdentity() throws Exception {
        mockMvc.perform(post(AUTHORIZATIONS)
                        .header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"device_label\":\"Laptop\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void createRejectsAMissingDeviceLabel() throws Exception {
        mockMvc.perform(post(AUTHORIZATIONS)
                        .headers(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"device_label\":\"  \"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void listReturnsMetadataOnly() throws Exception {
        UUID id = UUID.randomUUID();
        when(service.listAuthorizations("challenge-1", "10000000-0000-4000-8000-000000000001"))
                .thenReturn(List.of(new TeacherGitAuthorizationMetadata(id, "Laptop", NOW.minusSeconds(60),
                        NOW, NOW.plusSeconds(3600), null)));

        String body = mockMvc.perform(get(AUTHORIZATIONS).headers(professor()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].authorization_id").value(id.toString()))
                .andExpect(jsonPath("$[0].device_label").value("Laptop"))
                .andReturn().getResponse().getContentAsString();

        JsonNode item = JsonMapper.builder().build().readTree(body).get(0);
        assertThat(item.propertyNames()).containsExactlyInAnyOrder(
                "authorization_id", "device_label", "created_at", "last_used_at", "expires_at", "revoked_at");
        assertThat(body).doesNotContain("bearer", "token", "hash");
    }

    @Test
    void revokeReturnsNoContentAndDelegates() throws Exception {
        UUID id = UUID.randomUUID();
        mockMvc.perform(delete(AUTHORIZATIONS + "/" + id).headers(professor()))
                .andExpect(status().isNoContent());
        verify(service).revoke("challenge-1", "10000000-0000-4000-8000-000000000001", id);
    }

    @Test
    void exchangeWorksWithoutAGatewayUserIdentityAndNeverCachesTheBearer() throws Exception {
        UUID id = UUID.randomUUID();
        when(sourceResolver.resolve(any())).thenReturn("10.0.0.1");
        when(service.exchange("one-use-code", null)).thenReturn(new TeacherGitBootstrapExchange(id, "challenge-1",
                "reusable-bearer", NOW.plusSeconds(3600)));

        mockMvc.perform(post(EXCHANGE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bootstrap_code\":\"one-use-code\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.authorization_id").value(id.toString()))
                .andExpect(jsonPath("$.challenge_id").value("challenge-1"))
                .andExpect(jsonPath("$.bearer_token").value("reusable-bearer"))
                .andExpect(jsonPath("$.expires_at").exists());

        verify(limiter).acquire("10.0.0.1");
        verifyNoMoreInteractions(limiter);
    }

    @Test
    void exchangeAnswersAGenericRefusalThatDoesNotLeakTheBootstrapState() throws Exception {
        when(sourceResolver.resolve(any())).thenReturn("10.0.0.1");
        when(service.exchange(any(), any())).thenThrow(new TeacherGitBootstrapInvalidException());

        String body = mockMvc.perform(post(EXCHANGE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bootstrap_code\":\"guess\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/teacher-git-bootstrap-invalid"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContainIgnoringCase("consumed", "expired", "unknown", "guess");
    }

    @Test
    void exchangeIsRateLimitedWithRetryAfter() throws Exception {
        when(sourceResolver.resolve(any())).thenReturn("10.0.0.1");
        org.mockito.Mockito.doThrow(new TeacherGitExchangeRateLimitedException(7))
                .when(limiter).acquire("10.0.0.1");

        mockMvc.perform(post(EXCHANGE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bootstrap_code\":\"one-use-code\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "7"));
        verifyNoInteractions(service);
    }

    @Test
    void everyRouteIsScopedToTheConfiguredPrivatePrefix() {
        assertThat(TeacherGitAuthorizationController.class.getAnnotation(
                org.springframework.web.bind.annotation.RequestMapping.class).value())
                .containsExactly("${app.api.private-path}/challenges/{challengeId}/git-local/authorizations");
        assertThat(TeacherGitBootstrapExchangeController.class.getAnnotation(
                org.springframework.web.bind.annotation.RequestMapping.class).value())
                .containsExactly("${app.api.private-path}/git-local/bootstrap/exchange");
    }

    private static HttpHeaders professor() {
        return user("10000000-0000-4000-8000-000000000001", "PROFESSOR");
    }

    private static HttpHeaders user(String id, String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, id);
        headers.add(IdentityHeaders.USER_ROLES, role);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }
}
