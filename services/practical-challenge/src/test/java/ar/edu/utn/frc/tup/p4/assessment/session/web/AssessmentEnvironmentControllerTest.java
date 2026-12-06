package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopRequirementsProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AssessmentEnvironmentResponse;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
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

import java.util.Optional;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AssessmentEnvironmentController.class,
        properties = "app.assessment.desktop.image-ref=" + AssessmentEnvironmentControllerTest.IMAGE_REF)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({SecurityConfig.class, GatewayIdentityFilter.class, AuthzConfiguration.class})
class AssessmentEnvironmentControllerTest {

    static final String IMAGE_REF = "registro.example.invalid/aulaquest/tpi-desktop@sha256:"
            + "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";

    private static final String WINDOWS = "irm 'https://aulaquest.example.edu/api/practical-challenge/public/"
            + "assessment/launch/install.ps1?lang=ES' | iex";

    private static final String LINUX = "curl -fsSL 'https://aulaquest.example.edu/api/practical-challenge/public/"
            + "assessment/launch/install.sh?lang=ES' | bash";

    private static final String OPEN_WINDOWS = "irm 'https://aulaquest.example.edu/api/practical-challenge/public/"
            + "assessment/launch/open.ps1?lang=ES' | iex";

    private static final String OPEN_LINUX = "curl -fsSL 'https://aulaquest.example.edu/api/practical-challenge/public/"
            + "assessment/launch/open.sh?lang=ES' | bash";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private InstallCommandFactory installCommands;

    @MockitoBean
    private ToolchainAnswers toolchains;

    /**
     * The environment is the general desktop image, answered without an attempt, a code or a session:
     * the same value the pairing-codes answer carries, so any practical challenge gets it. It also
     * carries the requirements the install script checks, the localized installers, the open commands
     * and the readiness of the toolchains.
     * @throws Exception when the request cannot be performed
     */
    @Test
    void answersTheImageTheRequirementsTheInstallAndOpenCommandsAndTheToolchains() throws Exception {
        when(installCommands.windowsCommand(InstallLanguage.ES)).thenReturn(Optional.of(WINDOWS));
        when(installCommands.linuxCommand(InstallLanguage.ES)).thenReturn(Optional.of(LINUX));
        when(installCommands.openWindowsCommand(any())).thenReturn(Optional.of(OPEN_WINDOWS));
        when(installCommands.openLinuxCommand(any())).thenReturn(Optional.of(OPEN_LINUX));
        when(toolchains.answer()).thenReturn(new AssessmentEnvironmentResponse.Toolchains(
                AssessmentEnvironmentResponse.Toolchain.ready(IMAGE_REF),
                AssessmentEnvironmentResponse.Toolchain.notConfigured("app.assessment.stack.languages.javascript.image"),
                AssessmentEnvironmentResponse.Toolchain.notConfigured("app.assessment.stack.languages.csharp.image")));

        mockMvc.perform(get("/api/practical-challenge/public/assessment/environment?lang=es"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.image_ref").value(IMAGE_REF))
                .andExpect(jsonPath("$.requirements.minimum.ram_gb").value(8))
                .andExpect(jsonPath("$.requirements.minimum.disk_gb").value(4))
                .andExpect(jsonPath("$.requirements.minimum.cpu_cores").value(2))
                .andExpect(jsonPath("$.requirements.recommended.ram_gb").value(16))
                .andExpect(jsonPath("$.requirements.recommended.disk_gb").value(15))
                .andExpect(jsonPath("$.requirements.recommended.cpu_cores").value(4))
                .andExpect(jsonPath("$.requirements.docker_version").value("24.0"))
                .andExpect(jsonPath("$.requirements.windows_build").value(19044))
                .andExpect(jsonPath("$.install_commands.windows").value(WINDOWS))
                .andExpect(jsonPath("$.install_commands.linux").value(LINUX))
                .andExpect(jsonPath("$.open_commands.windows").value(OPEN_WINDOWS))
                .andExpect(jsonPath("$.open_commands.linux").value(OPEN_LINUX))
                .andExpect(jsonPath("$.toolchains.java.status").value("ready"))
                .andExpect(jsonPath("$.toolchains.java.image_ref").value(IMAGE_REF))
                .andExpect(jsonPath("$.toolchains.java.missing_property").doesNotExist())
                .andExpect(jsonPath("$.toolchains.node.status").value("not-configured"))
                .andExpect(jsonPath("$.toolchains.node.missing_property")
                        .value("app.assessment.stack.languages.javascript.image"))
                .andExpect(jsonPath("$.toolchains.node.image_ref").doesNotExist());

        verify(installCommands).windowsCommand(InstallLanguage.ES);
        verify(installCommands).linuxCommand(InstallLanguage.ES);
    }

    /**
     * The open commands follow the install commands: with no public base URL or a local image they are
     * an explicit null, while the toolchains still answer.
     * @throws Exception when the request cannot be performed
     */
    @Test
    void openCommandsAreNullWhenTheyCannotBeOffered() throws Exception {
        when(installCommands.openWindowsCommand(any())).thenReturn(Optional.empty());
        when(installCommands.openLinuxCommand(any())).thenReturn(Optional.of(OPEN_LINUX));

        mockMvc.perform(get("/api/practical-challenge/public/assessment/environment"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.open_commands").value(nullValue()));
    }

    /**
     * Without a public base URL or with a local image the factory offers nothing, and the answer says so
     * with an explicit null instead of leaving the field out.
     * @throws Exception when the request cannot be performed
     */
    @Test
    void installCommandsAreNullWhenTheyCannotBeOffered() throws Exception {
        when(installCommands.windowsCommand(any())).thenReturn(Optional.empty());
        when(installCommands.linuxCommand(any())).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/practical-challenge/public/assessment/environment"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requirements.minimum.ram_gb").value(8))
                .andExpect(jsonPath("$.install_commands").value(nullValue()));
    }

    /**
     * Without a language the installers and the open commands are asked in English.
     * @throws Exception when the request cannot be performed
     */
    @Test
    void aMissingOrUnknownLanguageAsksTheInstallersForEnglish() throws Exception {
        mockMvc.perform(get("/api/practical-challenge/public/assessment/environment"))
                .andExpect(status().isOk());
        verify(installCommands).windowsCommand(InstallLanguage.EN);
        verify(installCommands).linuxCommand(InstallLanguage.EN);
        verify(installCommands).openWindowsCommand(InstallLanguage.EN);
        verify(installCommands).openLinuxCommand(InstallLanguage.EN);

        mockMvc.perform(get("/api/practical-challenge/public/assessment/environment?lang=xx"))
                .andExpect(status().isOk());
        verify(installCommands, times(2)).windowsCommand(InstallLanguage.EN);
        verify(installCommands, times(2)).openLinuxCommand(InstallLanguage.EN);
    }

    /** The properties of the slice. */
    @TestConfiguration
    @EnableWebSecurity
    @EnableConfigurationProperties({DesktopAppProperties.class, DesktopRequirementsProperties.class})
    static class WebSecuritySliceConfig {
    }
}
