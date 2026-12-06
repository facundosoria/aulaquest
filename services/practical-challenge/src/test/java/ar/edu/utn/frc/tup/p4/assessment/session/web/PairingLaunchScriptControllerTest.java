package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingPepperNotConfiguredException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopRequirementsProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.LaunchScriptRateLimiter;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The launch script routes as an anonymous caller sees them: plain text, no auth header, no contract
 * header, errors that never turn into problem+json.
 */
@WebMvcTest(controllers = PairingLaunchScriptController.class, properties = "app.assessment.desktop.image-ref="
        + PairingLaunchScriptControllerTest.IMAGE_REF)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({SessionExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class})
class PairingLaunchScriptControllerTest {

    static final String IMAGE_REF =
            "registro.example.invalid/aulaquest/tpi-desktop@sha256:7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";
    private static final String OPEN_PS1 = "/api/practical-challenge/public/assessment/launch/open.ps1";
    private static final String OPEN_SH = "/api/practical-challenge/public/assessment/launch/open.sh";
    private static final String PS1 = "/api/practical-challenge/public/assessment/launch/run.ps1";
    private static final String SH = "/api/practical-challenge/public/assessment/launch/run.sh";
    private static final String CODE = "7KQX-M2XP";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PairingCodeService codes;

    @MockitoBean
    private LaunchScriptRateLimiter rateLimiter;

    @MockitoBean
    private ClientIpResolver clientIps;

    /** Brings the security wiring and the typed image setting into the web slice. */
    @TestConfiguration
    @EnableWebSecurity
    @EnableConfigurationProperties({DesktopAppProperties.class, DesktopRequirementsProperties.class})
    static class WebSecuritySliceConfig {
    }

    @BeforeEach
    void setUp() {
        when(clientIps.resolve(any())).thenReturn("203.0.113.9");
    }

    @Test
    void anAnonymousCallerGetsThePowerShellLauncherAsPlainText() throws Exception {
        when(codes.isLive(CODE)).thenReturn(true);

        MvcResult result = mockMvc.perform(get(PS1).param("code", CODE))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn();

        assertThat(result.getResponse().getContentAsString())
                .isEqualTo(LaunchScripts.render(LaunchScriptRenderer.Shell.POWERSHELL, CODE, IMAGE_REF))
                .contains("TPI_PAIRING_CODE=" + CODE, IMAGE_REF);
    }

    @Test
    void anAnonymousCallerGetsThePosixLauncherAsPlainText() throws Exception {
        when(codes.isLive(CODE)).thenReturn(true);

        MvcResult result = mockMvc.perform(get(SH).param("code", CODE))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn();

        assertThat(result.getResponse().getContentAsString())
                .isEqualTo(LaunchScripts.render(LaunchScriptRenderer.Shell.POSIX, CODE, IMAGE_REF))
                .startsWith("#!/usr/bin/env bash\n");
    }

    @Test
    void theRouteNeedsNeitherIdentityNorContractHeaders() throws Exception {
        when(codes.isLive(CODE)).thenReturn(true);

        mockMvc.perform(get(PS1).param("code", CODE)).andExpect(status().isOk());
        mockMvc.perform(get(SH).param("code", CODE)).andExpect(status().isOk());
    }

    @Test
    void aClientThatOnlyAcceptsJsonStillGetsText() throws Exception {
        when(codes.isLive(CODE)).thenReturn(true);

        mockMvc.perform(get(SH).param("code", CODE).accept("application/json"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"));
    }

    @Test
    void theCodeIsOnlyLookedAtNeverConsumed() throws Exception {
        when(codes.isLive(CODE)).thenReturn(true);

        mockMvc.perform(get(PS1).param("code", CODE)).andExpect(status().isOk());
        mockMvc.perform(get(SH).param("code", CODE)).andExpect(status().isOk());

        verify(codes, never()).consume(anyString());
    }

    @Test
    void aCodeThatIsNotLiveGetsTheInvalidCodeScriptWith200() throws Exception {
        when(codes.isLive("ZZZZ-ZZZZ")).thenReturn(false);

        mockMvc.perform(get(PS1).param("code", "ZZZZ-ZZZZ"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"))
                .andExpect(content().string(LaunchScripts.invalidCode(LaunchScriptRenderer.Shell.POWERSHELL)));
        mockMvc.perform(get(SH).param("code", "ZZZZ-ZZZZ"))
                .andExpect(status().isOk())
                .andExpect(content().string(LaunchScripts.invalidCode(LaunchScriptRenderer.Shell.POSIX)));
    }

    @Test
    void aMissingCodeAndAHostileCodeGetTheInvalidCodeScript() throws Exception {
        mockMvc.perform(get(PS1)).andExpect(status().isOk())
                .andExpect(content().string(LaunchScripts.invalidCode(LaunchScriptRenderer.Shell.POWERSHELL)));
        mockMvc.perform(get(SH).param("code", "'; rm -rf / #")).andExpect(status().isOk())
                .andExpect(content().string(LaunchScripts.invalidCode(LaunchScriptRenderer.Shell.POSIX)));
    }

    @Test
    void aSourceOverTheLimitGets429WithRetryAfterAsOneLineOfText() throws Exception {
        doThrow(new SourceRateLimitedException(42)).when(rateLimiter).acquire("203.0.113.9");

        mockMvc.perform(get(PS1).param("code", CODE))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "42"))
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().string("Too many requests. Try again in 42 seconds.\n"));

        verify(codes, never()).isLive(any());
    }

    @Test
    void anUnexpectedFailureGets503AsOneLineOfTextNeverProblemJson() throws Exception {
        when(codes.isLive(CODE)).thenThrow(new PairingPepperNotConfiguredException());

        mockMvc.perform(get(SH).param("code", CODE))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(content().string(containsString("temporarily unavailable")));
    }

    @Test
    void aBlankOrWhitespaceOnlyCodeGetsTheInvalidCodeScript() throws Exception {
        for (String blank : new String[] {"", " ", "   ", "\t"}) {
            mockMvc.perform(get(PS1).param("code", blank)).andExpect(status().isOk())
                    .andExpect(content().string(
                            LaunchScripts.invalidCode(LaunchScriptRenderer.Shell.POWERSHELL)));
            mockMvc.perform(get(SH).param("code", blank)).andExpect(status().isOk())
                    .andExpect(content().string(LaunchScripts.invalidCode(LaunchScriptRenderer.Shell.POSIX)));
        }
    }

    @Test
    void aRepeatedCodeParameterIsNeverTreatedAsOneOfThem() throws Exception {
        when(codes.isLive(CODE)).thenReturn(true);
        when(codes.isLive("ABCD-EFGH")).thenReturn(true);

        mockMvc.perform(get(SH + "?code=" + CODE + "&code=ABCD-EFGH")).andExpect(status().isOk())
                .andExpect(content().string(LaunchScripts.invalidCode(LaunchScriptRenderer.Shell.POSIX)));
        mockMvc.perform(get(PS1 + "?code=ABCD-EFGH&code=" + CODE)).andExpect(status().isOk())
                .andExpect(content().string(
                        LaunchScripts.invalidCode(LaunchScriptRenderer.Shell.POWERSHELL)));
    }

    @Test
    void onlyGetIsAllowed() throws Exception {
        mockMvc.perform(post(PS1).param("code", CODE)).andExpect(status().isMethodNotAllowed());
    }

    @Test
    void theOpenPowerShellLauncherIsTheOpenScriptAsPlainTextWithoutAnyCode() throws Exception {
        MvcResult result = mockMvc.perform(get(OPEN_PS1))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn();

        assertThat(result.getResponse().getContentAsString())
                .isEqualTo(LaunchScripts.renderOpen(LaunchScriptRenderer.Shell.POWERSHELL, IMAGE_REF))
                .contains(IMAGE_REF)
                .doesNotContain("TPI_PAIRING_CODE");
    }

    @Test
    void theOpenPosixLauncherIsTheOpenScriptAsPlainTextWithoutAnyCode() throws Exception {
        MvcResult result = mockMvc.perform(get(OPEN_SH))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn();

        assertThat(result.getResponse().getContentAsString())
                .isEqualTo(LaunchScripts.renderOpen(LaunchScriptRenderer.Shell.POSIX, IMAGE_REF))
                .startsWith("#!/usr/bin/env bash\n")
                .doesNotContain("TPI_PAIRING_CODE");
    }

    @Test
    void aQueryOrHeaderOnTheOpenRoutesBesidesTheLanguageChangesNothingAndIsNeverEchoed() throws Exception {
        String plainPowerShell = mockMvc.perform(get(OPEN_PS1))
                .andReturn().getResponse().getContentAsString();
        String plainPosix = mockMvc.perform(get(OPEN_SH))
                .andReturn().getResponse().getContentAsString();

        String withPowerShell = mockMvc.perform(get(OPEN_PS1 + "?code=" + CODE + "&runtime=vm")
                        .header("X-Pairing-Code", CODE))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String withPosix = mockMvc.perform(get(OPEN_SH + "?code=" + CODE).header("X-Pairing-Code", CODE))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(withPowerShell).isEqualTo(plainPowerShell).doesNotContain(CODE);
        assertThat(withPosix).isEqualTo(plainPosix).doesNotContain(CODE);
        verify(codes, never()).isLive(any());
        verify(codes, never()).consume(anyString());
    }

    @Test
    void aSourceOverTheLimitGets429ForTheOpenRoutesToo() throws Exception {
        doThrow(new SourceRateLimitedException(7)).when(rateLimiter).acquire("203.0.113.9");

        mockMvc.perform(get(OPEN_PS1))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "7"))
                .andExpect(content().string("Too many requests. Try again in 7 seconds.\n"));
        mockMvc.perform(get(OPEN_SH))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "7"));
    }

    @Test
    void anUnexpectedFailureGets503ForTheOpenRoutesAsOneLineOfText() throws Exception {
        doThrow(new IllegalStateException("limiter down")).when(rateLimiter).acquire("203.0.113.9");

        mockMvc.perform(get(OPEN_SH))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"))
                .andExpect(content().string(containsString("temporarily unavailable")));
    }

    @Test
    void theLanguageOfEveryRoutePicksTheMessagesAndAnUnknownOneIsEnglish() throws Exception {
        when(codes.isLive(CODE)).thenReturn(true);

        assertThat(mockMvc.perform(get(OPEN_PS1 + "?lang=es")).andReturn().getResponse().getContentAsString())
                .isEqualTo(LaunchScriptRenderer.renderOpen(LaunchScriptRenderer.Shell.POWERSHELL, IMAGE_REF,
                        InstallLanguage.ES, LaunchScripts.REQUIREMENTS))
                .contains("Lanzador del IDE");
        assertThat(mockMvc.perform(get(SH).param("code", CODE).param("lang", "pt")).andReturn().getResponse()
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8))
                .isEqualTo(LaunchScriptRenderer.render(LaunchScriptRenderer.Shell.POSIX, CODE, IMAGE_REF,
                        InstallLanguage.PT, LaunchScripts.REQUIREMENTS));
        assertThat(mockMvc.perform(get(OPEN_SH + "?lang=xx")).andReturn().getResponse().getContentAsString())
                .isEqualTo(LaunchScripts.renderOpen(LaunchScriptRenderer.Shell.POSIX, IMAGE_REF));
    }

    @Test
    void theOpenRoutesOnlyAcceptGet() throws Exception {
        mockMvc.perform(post(OPEN_PS1)).andExpect(status().isMethodNotAllowed());
    }
}
