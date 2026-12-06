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

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AssessmentEnvironmentController.class,
        properties = "app.assessment.desktop.image-ref=")
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({SecurityConfig.class, GatewayIdentityFilter.class, AuthzConfiguration.class})
class AssessmentEnvironmentWithoutImageControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private InstallCommandFactory installCommands;

    @MockitoBean
    private ToolchainAnswers toolchains;

    /**
     * While no image is published the answer carries an explicit null, the state the web reads as
     * "not published yet" (the same condition that leaves desktop_image_ref out of the pairing answer),
     * and no install or open command; the requirements are still there, and every toolchain reports its
     * missing setting by name.
     * @throws Exception when the request cannot be performed
     */
    @Test
    void answersNoImageAndNoCommandsWhileNoneIsConfigured() throws Exception {
        when(installCommands.windowsCommand(any())).thenReturn(Optional.empty());
        when(installCommands.linuxCommand(any())).thenReturn(Optional.empty());
        when(toolchains.answer()).thenReturn(new AssessmentEnvironmentResponse.Toolchains(
                AssessmentEnvironmentResponse.Toolchain.notConfigured("app.assessment.stack.image"),
                AssessmentEnvironmentResponse.Toolchain.notConfigured("app.assessment.stack.languages.javascript.image"),
                AssessmentEnvironmentResponse.Toolchain.notConfigured("app.assessment.stack.languages.csharp.image")));

        mockMvc.perform(get("/api/practical-challenge/public/assessment/environment"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.image_ref").value(nullValue()))
                .andExpect(jsonPath("$.install_commands").value(nullValue()))
                .andExpect(jsonPath("$.open_commands").value(nullValue()))
                .andExpect(jsonPath("$.requirements.minimum.ram_gb").value(8))
                .andExpect(jsonPath("$.requirements.windows_build").value(19044))
                .andExpect(jsonPath("$.toolchains.java.status").value("not-configured"))
                .andExpect(jsonPath("$.toolchains.java.missing_property").value("app.assessment.stack.image"));
    }

    /** The properties of the slice. */
    @TestConfiguration
    @EnableWebSecurity
    @EnableConfigurationProperties({DesktopAppProperties.class, DesktopRequirementsProperties.class})
    static class WebSecuritySliceConfig {
    }
}
