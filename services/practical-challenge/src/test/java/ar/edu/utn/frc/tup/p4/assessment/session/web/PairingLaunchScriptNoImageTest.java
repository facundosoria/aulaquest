package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopRequirementsProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.LaunchScriptRateLimiter;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * With no app image configured (the empty {@code app.assessment.desktop.image-ref}) a live code still gets a
 * 200 and a script that explains the situation, never a command.
 */
@WebMvcTest(controllers = PairingLaunchScriptController.class, properties = "app.assessment.desktop.image-ref=")
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({SessionExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class})
class PairingLaunchScriptNoImageTest {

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

    @Test
    void aLiveCodeWithoutAnImageGetsTheNotConfiguredScriptWith200() throws Exception {
        when(clientIps.resolve(any())).thenReturn("203.0.113.9");
        when(codes.isLive(CODE)).thenReturn(true);

        mockMvc.perform(get(PS1).param("code", CODE)).andExpect(status().isOk())
                .andExpect(content().string(LaunchScripts.imageNotConfigured(LaunchScriptRenderer.Shell.POWERSHELL)));
        mockMvc.perform(get(SH).param("code", CODE)).andExpect(status().isOk())
                .andExpect(content().string(LaunchScripts.imageNotConfigured(LaunchScriptRenderer.Shell.POSIX)));
    }

    @Test
    void theOpenLaunchersWithoutAnImageGetTheNotConfiguredScriptWith200() throws Exception {
        when(clientIps.resolve(any())).thenReturn("203.0.113.9");

        mockMvc.perform(get(OPEN_PS1)).andExpect(status().isOk())
                .andExpect(content().string(LaunchScripts.imageNotConfigured(LaunchScriptRenderer.Shell.POWERSHELL)));
        mockMvc.perform(get(OPEN_SH)).andExpect(status().isOk())
                .andExpect(content().string(LaunchScripts.imageNotConfigured(LaunchScriptRenderer.Shell.POSIX)));
    }
}
