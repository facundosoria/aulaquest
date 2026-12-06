package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.LaunchScriptRateLimiter;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.VmReleaseProperties;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The macOS installer route as an anonymous caller sees it: plain text, no auth, no problem+json. */
@WebMvcTest(controllers = VmInstallScriptController.class, properties = {
        "app.assessment.desktop.vm-release.base-url=https://github.com/org/releases/download/v1.0.0",
        "app.assessment.desktop.vm-release.sha256=" + VmInstallScriptControllerTest.SHA,
        "app.assessment.desktop.vm-release.version=1.0.0"})
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({SessionExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class})
class VmInstallScriptControllerTest {

    static final String SHA = "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";

    private static final String URL = "/api/practical-challenge/public/assessment/launch/install-vm.sh";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LaunchScriptRateLimiter rateLimiter;

    @MockitoBean
    private ClientIpResolver clientIps;

    @MockitoBean
    private VmInstallCommandFactory installCommands;

    @TestConfiguration
    @EnableWebSecurity
    @EnableConfigurationProperties(VmReleaseProperties.class)
    static class WebSecuritySliceConfig {
    }

    @BeforeEach
    void setUp() {
        when(clientIps.resolve(any())).thenReturn("203.0.113.9");
    }

    @Test
    void installerEndpointsKeepTheirDocumentedResponses() throws Exception {
        for (String name : new String[] {"install", "installApple", "installIntel"}) {
            var method = VmInstallScriptController.class.getMethod(name, HttpServletRequest.class, String.class);
            var responses = AnnotatedElementUtils.findMergedAnnotation(method, ApiResponses.class);
            assertThat(responses).isNotNull();
            assertThat(responses.value()).extracting(response -> response.responseCode())
                    .containsExactly("200", "429", "503");
        }
    }

    @Test
    void anAnonymousCallerGetsTheInstallerAsPlainText() throws Exception {
        MvcResult result = mockMvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).contains(SHA, "app.tar.gz", "shasum");
    }

    @Test
    void aSourceOverTheLimitGetsA429WithRetryAfterAsPlainText() throws Exception {
        doThrow(new SourceRateLimitedException(30)).when(rateLimiter).acquire("203.0.113.9");

        mockMvc.perform(get(URL))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "30"))
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"));
    }

    @Test
    void anUnexpectedFailureIsA503WithOneLineOfText() throws Exception {
        doThrow(new IllegalStateException("boom")).when(rateLimiter).acquire("203.0.113.9");

        mockMvc.perform(get(URL))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"));
    }

    @Test
    void theLaunchPageGetsTheInstallCommandWithoutAPairingCode() throws Exception {
        String command = "curl -fsSL 'https://api.test/api/practical-challenge/public/assessment/launch/install-vm.sh' | sh";
        when(installCommands.installCommand(InstallLanguage.EN)).thenReturn(Optional.of(command));

        mockMvc.perform(get("/api/practical-challenge/public/assessment/launch/install-command"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"))
                .andExpect(content().string(command));
    }

    @Test
    void thereIsNoInstallCommandWhileTheAppIsNotPublished() throws Exception {
        when(installCommands.installCommand(InstallLanguage.EN)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/practical-challenge/public/assessment/launch/install-command"))
                .andExpect(status().isNoContent());
    }

    @Test
    void theInstallCommandSharesTheRateLimitOfTheScripts() throws Exception {
        doThrow(new SourceRateLimitedException(30)).when(rateLimiter).acquire("203.0.113.9");

        mockMvc.perform(get("/api/practical-challenge/public/assessment/launch/install-command"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "30"));
    }

    @Test
    void eachKindOfMacHasItsOwnInstaller() throws Exception {
        String apple = mockMvc.perform(get("/api/practical-challenge/public/assessment/launch/install-vm-apple.sh"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"))
                .andReturn().getResponse().getContentAsString();
        String intel = mockMvc.perform(get("/api/practical-challenge/public/assessment/launch/install-vm-intel.sh"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(apple).contains("case 'apple':$chip in");
        assertThat(intel).contains("case 'intel':$chip in");
    }

    @Test
    void theLaunchPageGetsTheCommandOfEachKindOfMac() throws Exception {
        String apple = "curl -fsSL 'https://api.test/api/practical-challenge/public/assessment/launch/install-vm-apple.sh' | sh";
        when(installCommands.installCommand(MacChip.APPLE, InstallLanguage.EN)).thenReturn(Optional.of(apple));
        when(installCommands.installCommand(MacChip.INTEL, InstallLanguage.EN)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/practical-challenge/public/assessment/launch/install-command?chip=apple"))
                .andExpect(status().isOk())
                .andExpect(content().string(apple));
        mockMvc.perform(get("/api/practical-challenge/public/assessment/launch/install-command?chip=intel"))
                .andExpect(status().isNoContent());
    }

    @Test
    void theInstallerAndItsCommandSpeakTheLanguageAskedFor() throws Exception {
        String command = "curl -fsSL 'https://api.test/api/practical-challenge/public/assessment/launch/install-vm.sh?lang=ES' | sh";
        when(installCommands.installCommand(InstallLanguage.ES)).thenReturn(Optional.of(command));

        mockMvc.perform(get("/api/practical-challenge/public/assessment/launch/install-command?lang=es"))
                .andExpect(status().isOk())
                .andExpect(content().string(command));
        String script = mockMvc.perform(get("/api/practical-challenge/public/assessment/launch/install-vm-apple.sh?lang=es"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(script).contains("Instalador del IDE de prácticos para macOS", "Cómo resolverlo:");
    }

    @Test
    void anUnknownChipIsA400() throws Exception {
        mockMvc.perform(get("/api/practical-challenge/public/assessment/launch/install-command?chip=risc"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"));
    }
}
