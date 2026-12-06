package ar.edu.utn.frc.tup.p4.workspace.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.workspace.support.TestGitProviderConfiguration;
import ar.edu.utn.frc.tup.p4.workspace.validation.application.TemplateValidator;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

import java.util.UUID;

/**
 * Default deployment ({@code shadow}): the validation runs after every saved version, is stored and exposed, and
 * never changes the certification, so a template with a leaked key is still certified exactly as before.
 */
@SpringBootTest(properties = {
        "app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
class TemplateValidationShadowIntegrationTest extends AbstractTemplateValidationIntegration {

    @Test
    void aSavedTemplateIsValidatedAndTheVerdictIsExposedWithoutChangingTheCertification() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createChallengeAs(professor);
        mockMvc.perform(validationOf(challenge, professor)).andExpect(status().isNotFound());

        saveTemplate(challenge, professor, ",{\"path\":\"template/starter/key.txt\","
                + "\"content\":\"-----BEGIN RSA PRIVATE KEY-----\\nabc\"}");

        mockMvc.perform(validationOf(challenge, professor)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INVALID"))
                .andExpect(jsonPath("$.validator_version").value(TemplateValidator.VERSION))
                .andExpect(jsonPath("$.diagnostics[?(@.code=='INV-006')].severity").value("ERROR"))
                .andExpect(jsonPath("$.has_newer_commits").value(false));
        assertThat(certified(challenge)).as("shadow never blocks the certification").isTrue();
        mockMvc.perform(get(CHALLENGES + "/" + challenge + "/content/status").headers(user(professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.validation_status").value("INVALID"))
                .andExpect(jsonPath("$.validation_errors").value(1))
                .andExpect(jsonPath("$.complete").value(true));
    }

    @Test
    void aCleanTemplateIsValidAndAskingAgainReturnsTheSameStoredReport() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createChallengeAs(professor);
        saveTemplate(challenge, professor, "");

        String first = mockMvc.perform(revalidate(challenge, professor)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String second = mockMvc.perform(revalidate(challenge, professor)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(first).contains("\"error_count\":0");
        assertThat(second).isEqualTo(first);
        assertThat(certified(challenge)).isTrue();
    }
}
