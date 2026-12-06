package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopRequirementsProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.LaunchScriptRateLimiter;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The public install routes as an anonymous caller sees them: plain text, no auth, no problem+json. */
@WebMvcTest(controllers = InstallScriptController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({SessionExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class})
class InstallScriptControllerTest {

    private static final String IMAGE_REF = "registro.example.invalid/aulaquest/tpi-desktop@sha256:"
            + "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";

    private static final String BASE = "/api/practical-challenge/public/assessment/launch";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private DesktopRequirementsProperties requirements;

    @MockitoBean
    private DesktopAppProperties desktopApp;

    @MockitoBean
    private LaunchScriptRateLimiter rateLimiter;

    @MockitoBean
    private ClientIpResolver clientIps;

    @TestConfiguration
    @EnableWebSecurity
    @EnableConfigurationProperties(DesktopRequirementsProperties.class)
    static class WebSecuritySliceConfig {
    }

    @BeforeEach
    void setUp() {
        when(clientIps.resolve(any())).thenReturn("203.0.113.9");
        when(desktopApp.configuredImageRef()).thenReturn(Optional.of(IMAGE_REF));
    }

    @Test
    void installerEndpointsKeepTheirDocumentedResponses() throws Exception {
        for (String name : new String[] {"installPowerShell", "installBash"}) {
            var method = InstallScriptController.class.getMethod(name, HttpServletRequest.class, String.class);
            var responses = AnnotatedElementUtils.findMergedAnnotation(method, ApiResponses.class);
            assertThat(responses).isNotNull();
            assertThat(responses.value()).extracting(response -> response.responseCode())
                    .containsExactly("200", "429", "503");
        }
    }

    @Test
    void anAnonymousCallerGetsTheWindowsInstallerAsPlainText() throws Exception {
        MvcResult result = mockMvc.perform(get(BASE + "/install.ps1"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn();

        assertThat(result.getResponse().getContentAsString())
                .contains("AulaQuest", "APP-E07")
                .doesNotContain("@@");
    }

    @Test
    void anAnonymousCallerGetsTheLinuxInstallerAsPlainText() throws Exception {
        MvcResult result = mockMvc.perform(get(BASE + "/install.sh"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn();

        assertThat(result.getResponse().getContentAsString())
                .contains("AulaQuest", "APP-E11")
                .doesNotContain("@@");
    }

    @Test
    void aMissingOrUnknownLanguageIsEnglish() throws Exception {
        String expected = InstallScriptRenderer.render(InstallScriptRenderer.Shell.POWERSHELL,
                InstallLanguage.EN, desktopApp, requirements);

        assertThat(body(BASE + "/install.ps1")).isEqualTo(expected);
        assertThat(body(BASE + "/install.ps1?lang=xx")).isEqualTo(expected);
    }

    @Test
    void eachLanguageIsServedInTheRequestedLanguage() throws Exception {
        assertThat(body(BASE + "/install.ps1?lang=es")).isEqualTo(InstallScriptRenderer.render(
                InstallScriptRenderer.Shell.POWERSHELL, InstallLanguage.ES, desktopApp, requirements));
        assertThat(body(BASE + "/install.ps1?lang=ES")).isEqualTo(InstallScriptRenderer.render(
                InstallScriptRenderer.Shell.POWERSHELL, InstallLanguage.ES, desktopApp, requirements));
        assertThat(body(BASE + "/install.sh?lang=pt")).isEqualTo(InstallScriptRenderer.render(
                InstallScriptRenderer.Shell.BASH, InstallLanguage.PT, desktopApp, requirements));
        assertThat(body(BASE + "/install.sh?lang=PT")).isEqualTo(InstallScriptRenderer.render(
                InstallScriptRenderer.Shell.BASH, InstallLanguage.PT, desktopApp, requirements));
    }

    @Test
    void withoutAnImageBothScriptsAnswer200WithE13() throws Exception {
        when(desktopApp.configuredImageRef()).thenReturn(Optional.empty());

        assertThat(body(BASE + "/install.ps1")).contains("APP-E13").doesNotContain("@@");
        assertThat(body(BASE + "/install.sh")).contains("APP-E13").doesNotContain("@@");
    }

    @Test
    void aSourceOverTheLimitGetsA429WithRetryAfterAsPlainText() throws Exception {
        doThrow(new SourceRateLimitedException(30)).when(rateLimiter).acquire("203.0.113.9");

        mockMvc.perform(get(BASE + "/install.sh"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "30"))
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"));
    }

    @Test
    void anUnexpectedFailureIsA503WithOneLineOfText() throws Exception {
        doThrow(new IllegalStateException("boom")).when(rateLimiter).acquire("203.0.113.9");

        mockMvc.perform(get(BASE + "/install.ps1"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/plain;charset=UTF-8"));
    }

    private String body(String url) throws Exception {
        return mockMvc.perform(get(url))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }
}
