package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web;

import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.command.TeacherGitCloneCommandFactory;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.command.TeacherGitCloneCommandInput;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.IssuedTeacherGitBootstrap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitBootstrapInvalidException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitSourceResolver;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialConfiguration;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialProperties;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP contract of the public teacher Git launch scripts: anonymous plain text,
 * no-store/nosniff, a generic non-executable error, no consumption and a rate
 * limit that does not share the exchange budget.
 */
@WebMvcTest(controllers = TeacherGitLaunchScriptController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({SecurityConfig.class, GatewayIdentityFilter.class, TeacherGitCredentialConfiguration.class})
@TestPropertySource(properties = {
        "app.teacher-git.base-url=https://practicos.example.test",
        "app.teacher-git.exchange.max-attempts-per-source=10",
        "app.teacher-git.exchange.max-attempts-global=100",
        "app.teacher-git.exchange.window=PT1M"})
class TeacherGitLaunchScriptControllerTest {

    private static final String BASE = "https://practicos.example.test";
    private static final String PRIVATE = "/api/practical-challenge";
    private static final String PS1 = PRIVATE + "/public/teacher-git/clone.ps1";
    private static final String SH = PRIVATE + "/public/teacher-git/clone.sh";
    private static final String CODE = "bootstrapCode_0123456789abcdefghijklmnop";
    private static final String CHALLENGE = "3f1c2b4a-5d6e-4f70-8a9b-0c1d2e3f4a5b";
    private static final String REPOSITORY_SLUG = "add-two-numbers-professor";
    private static final Instant NOW = Instant.parse("2026-10-30T12:00:00Z");
    private static final Instant EXPIRES = NOW.plus(Duration.ofMinutes(5));

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TeacherGitCredentialService service;

    @MockitoBean
    private TeacherGitCloneCommandFactory factory;

    @MockitoBean
    private TeacherGitSourceResolver sources;

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {

        @Bean
        @Primary
        Clock teacherGitLaunchClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @BeforeEach
    void setUp() {
        when(sources.resolve(any())).thenReturn("198.51.100." + UUID.randomUUID().hashCode());
        when(service.resolveLiveBootstrap(CODE)).thenReturn(issued());
        when(factory.build(any())).thenReturn("powershell script body");
        when(factory.buildBashScript(any())).thenReturn("#!/bin/sh\nbash script body\n");
    }

    @Test
    void anAnonymousCallerGetsThePowerShellScriptAsPlainText() throws Exception {
        mockMvc.perform(get(PS1).param("bootstrap_code", CODE))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().string("powershell script body"));

        verify(service).resolveLiveBootstrap(CODE);
        verify(factory).build(expectedInput());
    }

    @Test
    void anAnonymousCallerGetsTheBashScriptAsPlainText() throws Exception {
        mockMvc.perform(get(SH).param("bootstrap_code", CODE))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().string("#!/bin/sh\nbash script body\n"));

        verify(factory).buildBashScript(expectedInput());
    }

    @Test
    void theRouteNeedsNoIdentityAndIgnoresSpoofedIdentityTenantAndHostHeaders() throws Exception {
        mockMvc.perform(get(PS1).param("bootstrap_code", CODE)
                        .header(HttpHeaders.HOST, "attacker.example")
                        .header("X-Forwarded-Host", "attacker.example")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, "other-professor")
                        .header(IdentityHeaders.ORGANIZATION_ID, "00000000-0000-4000-8000-000000000099"))
                .andExpect(status().isOk())
                .andExpect(content().string("powershell script body"));

        verify(factory).build(expectedInput());
    }

    @Test
    void aRepeatedGetOnlyLooksAtTheBootstrap() throws Exception {
        mockMvc.perform(get(PS1).param("bootstrap_code", CODE)).andExpect(status().isOk());
        mockMvc.perform(get(SH).param("bootstrap_code", CODE)).andExpect(status().isOk());

        verify(service, Mockito.times(2)).resolveLiveBootstrap(CODE);
        verify(service, never()).exchange(anyString());
        verify(service, never()).createBootstrap(anyString(), anyString(), any());
    }

    @Test
    void anUnusableBootstrapGetsOneGenericNonExecutableAnswer() throws Exception {
        when(service.resolveLiveBootstrap(CODE)).thenThrow(new TeacherGitBootstrapInvalidException());

        String body = mockMvc.perform(get(PS1).param("bootstrap_code", CODE))
                .andExpect(status().isNotFound())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain(CODE).doesNotContainIgnoringCase(
                "consumed", "expired", "unknown", "challenge", "repository", "binding");
        verifyNoInteractions(factory);
    }

    @Test
    void absentBlankDuplicateAndMalformedBootstrapParametersNeverReachTheLookup() throws Exception {
        mockMvc.perform(get(PS1)).andExpect(status().isNotFound())
                .andExpect(content().string(TeacherGitLaunchScriptController.INVALID_SCRIPT));
        mockMvc.perform(get(PS1).param("bootstrap_code", "  ")).andExpect(status().isNotFound());
        mockMvc.perform(get(PS1 + "?bootstrap_code=" + CODE + "&bootstrap_code=other"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(TeacherGitLaunchScriptController.INVALID_SCRIPT));
        mockMvc.perform(get(SH + "?bootstrap_code=" + CODE + "&bootstrap_code=" + CODE))
                .andExpect(status().isNotFound());

        verifyNoInteractions(service);
        verifyNoInteractions(factory);
    }

    @Test
    void aSourceOverTheLaunchLimitGets429WithRetryAfterAndNeverReachesTheLookup() throws Exception {
        when(sources.resolve(any())).thenReturn("203.0.113.77");
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(get(PS1).param("bootstrap_code", CODE)).andExpect(status().isOk());
        }
        Mockito.clearInvocations(service);

        mockMvc.perform(get(PS1).param("bootstrap_code", CODE))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, org.hamcrest.Matchers.matchesPattern("\\d+")))
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().string(containsString("Too many requests")));

        verify(service, never()).resolveLiveBootstrap(anyString());
    }

    @Test
    void aMissingCanonicalBaseUrlIsAnsweredAsPlainTextUnavailable() throws Exception {
        TeacherGitCredentialProperties properties = new TeacherGitCredentialProperties(Duration.ofMinutes(5),
                Duration.ofDays(180), "", new TeacherGitCredentialProperties.Exchange(10, 100,
                Duration.ofMinutes(1), "X-Forwarded-For"));
        @SuppressWarnings("unchecked")
        ObjectProvider<TeacherGitCloneCommandFactory> provider = Mockito.mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(factory);
        TeacherGitLaunchScriptController controller = new TeacherGitLaunchScriptController(service, provider,
                properties, sources, Clock.fixed(NOW, ZoneOffset.UTC), PRIVATE);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", PS1);
        request.addParameter("bootstrap_code", CODE);

        var response = controller.clonePowerShell(CODE, request);

        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getHeaders().getContentType().toString()).isEqualTo("text/plain;charset=UTF-8");
        assertThat(response.getBody()).isEqualTo(TeacherGitLaunchScriptController.UNAVAILABLE);
    }

    @Test
    void onlyGetIsAllowed() throws Exception {
        mockMvc.perform(post(PS1).param("bootstrap_code", CODE)).andExpect(status().isMethodNotAllowed());
    }

    private static IssuedTeacherGitBootstrap issued() {
        return new IssuedTeacherGitBootstrap(UUID.randomUUID(), CODE, CHALLENGE,
                "https://github.com/org/template", REPOSITORY_SLUG, EXPIRES);
    }

    private static TeacherGitCloneCommandInput expectedInput() {
        return new TeacherGitCloneCommandInput(CODE, BASE + PRIVATE + "/git-local/bootstrap/exchange",
                BASE + PRIVATE + "/challenges/" + CHALLENGE + "/git-local/repository.git",
                REPOSITORY_SLUG, EXPIRES);
    }
}
