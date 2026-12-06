package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConfiguredRuntimeImage;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopAppProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DesktopRequirementsProperties;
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
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The toolchains of the practical environment answered over HTTP, with the real settings reader: a
 * usable image is ready, and an absent, unpinned or unresolvable setting is not configured, reported by
 * its name, without ever failing the whole answer.
 */
@WebMvcTest(controllers = AssessmentEnvironmentController.class, properties = {
        "app.assessment.desktop.image-ref=",
        "app.assessment.stack.image=not a digest",
        "app.assessment.stack.languages.javascript.image=" + AssessmentEnvironmentToolchainsTest.NODE_IMAGE,
        "app.assessment.stack.languages.csharp.image=${NO_SUCH_SETTING_FOR_THIS_TEST}"})
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({SecurityConfig.class, GatewayIdentityFilter.class, AuthzConfiguration.class,
        ToolchainAnswers.class, ConfiguredRuntimeImage.class})
class AssessmentEnvironmentToolchainsTest {

    static final String NODE_IMAGE = "registro.example.invalid/aulaquest/node-stack@sha256:"
            + "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";

    private static final String ENVIRONMENT = "/api/practical-challenge/public/assessment/environment";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private InstallCommandFactory installCommands;

    /**
     * Each toolchain answers on its own: the pinned node image is ready, the unpinned java image and the
     * unresolvable csharp setting are not configured, and the answer is a 200 that names the settings.
     * @throws Exception when the request cannot be performed
     */
    @Test
    void aBrokenToolchainSettingNeverFailsTheWholeAnswer() throws Exception {
        MvcResult result = mockMvc.perform(get(ENVIRONMENT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.toolchains.node.status").value("ready"))
                .andExpect(jsonPath("$.toolchains.node.image_ref").value(NODE_IMAGE))
                .andExpect(jsonPath("$.toolchains.java.status").value("not-configured"))
                .andExpect(jsonPath("$.toolchains.java.missing_property").value("app.assessment.stack.image"))
                .andExpect(jsonPath("$.toolchains.csharp.status").value("not-configured"))
                .andExpect(jsonPath("$.toolchains.csharp.missing_property")
                        .value("app.assessment.stack.languages.csharp.image"))
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertThat(body).doesNotContain("not a digest").doesNotContain("NO_SUCH_SETTING_FOR_THIS_TEST");
    }

    /** The properties of the slice. */
    @TestConfiguration
    @EnableWebSecurity
    @EnableConfigurationProperties({DesktopAppProperties.class, DesktopRequirementsProperties.class})
    static class WebSecuritySliceConfig {
    }
}
