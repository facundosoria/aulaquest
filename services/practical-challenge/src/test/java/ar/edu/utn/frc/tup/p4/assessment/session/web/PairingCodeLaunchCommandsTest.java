package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.IssuedPairingCode;
import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.VmReleaseProperties;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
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

import java.time.Instant;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The one-line launch commands of the pairing-codes answer, which exist only when the public base URL of
 * the scripts is configured, and whose host never comes from the request.
 */
@WebMvcTest(controllers = PairingCodeController.class, properties = {
        "app.assessment.desktop.image-ref=" + PairingCodeControllerTest.IMAGE_REF,
        "app.assessment.desktop.launch-script-base-url=https://aulaquest.example.edu/"})
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({SessionExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class,
        LaunchCommandFactory.class, LaunchRuntimeRegistry.class, ContainerLaunchRuntimeProfile.class,
        MicroVmLaunchRuntimeProfile.class, VmInstallCommandFactory.class})
class PairingCodeLaunchCommandsTest {

    private static final String ATTEMPT_ID = "8be1f600-32c8-4526-8a9f-8f16982bc33c";
    private static final String STUDENT_ID = "b5d151f1-9f08-45fd-b067-3bb163021b10";
    private static final String URL = "/api/practical-challenge/assessment/attempts/" + ATTEMPT_ID + "/pairing-codes";
    private static final String LAUNCH = "https://aulaquest.example.edu/api/practical-challenge/public/"
            + "assessment/launch/";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PairingCodeService service;

    /** Brings the security wiring and the typed settings into the web slice. */
    @TestConfiguration
    @EnableWebSecurity
    @EnableConfigurationProperties({DesktopAppProperties.class, VmReleaseProperties.class})
    static class WebSecuritySliceConfig {
    }

    private static HttpHeaders student() {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, STUDENT_ID);
        headers.add(IdentityHeaders.USER_ROLES, "STUDENT");
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }

    @Test
    void theAnswerCarriesTheTwoOneLinersBuiltFromTheConfiguredBaseUrl() throws Exception {
        when(service.issue(ATTEMPT_ID, STUDENT_ID)).thenReturn(new IssuedPairingCode("7KQX-M2XP",
                Instant.parse("2026-10-03T12:05:00Z"), "tpi-assessment://pair?code=7KQX-M2XP"));

        mockMvc.perform(post(URL).headers(student()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("7KQX-M2XP"))
                .andExpect(jsonPath("$.windows_launch_command")
                        .value("irm '" + LAUNCH + "run.ps1?code=7KQX-M2XP&lang=EN' | iex"))
                .andExpect(jsonPath("$.unix_launch_command")
                        .value("curl -fsSL '" + LAUNCH + "run.sh?code=7KQX-M2XP&lang=EN' | bash"));
    }

    @Test
    void theHostOfTheRequestNeverReachesTheCommands() throws Exception {
        when(service.issue(ATTEMPT_ID, STUDENT_ID)).thenReturn(new IssuedPairingCode("7KQX-M2XP",
                Instant.parse("2026-10-03T12:05:00Z"), "tpi-assessment://pair?code=7KQX-M2XP"));

        mockMvc.perform(post(URL).headers(student())
                        .header(HttpHeaders.HOST, "evil.example.net")
                        .header("X-Forwarded-Host", "evil.example.net")
                        .header("Forwarded", "host=evil.example.net;proto=https"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.windows_launch_command")
                        .value("irm '" + LAUNCH + "run.ps1?code=7KQX-M2XP&lang=EN' | iex"))
                .andExpect(jsonPath("$.unix_launch_command")
                        .value("curl -fsSL '" + LAUNCH + "run.sh?code=7KQX-M2XP&lang=EN' | bash"));
    }

    @Test
    void theRequestedLanguageReachesBothOneLiners() throws Exception {
        when(service.issue(ATTEMPT_ID, STUDENT_ID)).thenReturn(new IssuedPairingCode("7KQX-M2XP",
                Instant.parse("2026-10-03T12:05:00Z"), "tpi-assessment://pair?code=7KQX-M2XP"));

        mockMvc.perform(post(URL + "?lang=es").headers(student()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.windows_launch_command")
                        .value("irm '" + LAUNCH + "run.ps1?code=7KQX-M2XP&lang=ES' | iex"))
                .andExpect(jsonPath("$.unix_launch_command")
                        .value("curl -fsSL '" + LAUNCH + "run.sh?code=7KQX-M2XP&lang=ES' | bash"));
    }
}
