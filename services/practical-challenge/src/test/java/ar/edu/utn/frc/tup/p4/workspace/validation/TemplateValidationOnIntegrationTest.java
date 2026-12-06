package ar.edu.utn.frc.tup.p4.workspace.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.workspace.support.TestGitProviderConfiguration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

import java.util.UUID;

/**
 * Enforced deployment ({@code on}): a saved version is certified only after the validation passes, so a template
 * with a leaked key stays uncertified and its reason is readable, while a clean one is certified as before. A
 * validation error also shows in the content status as an unmet piece.
 */
@SpringBootTest(properties = {
        "app.template-validation.mode=on",
        "app.git.default-provider=local",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
class TemplateValidationOnIntegrationTest extends AbstractTemplateValidationIntegration {

    @Test
    void aTemplateWithALeakedKeyIsNotCertifiedAndTheReasonIsReadable() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createChallengeAs(professor);

        saveTemplate(challenge, professor, ",{\"path\":\"template/starter/key.txt\","
                + "\"content\":\"-----BEGIN RSA PRIVATE KEY-----\\nabc\"}");

        assertThat(certified(challenge)).as("an ERROR blocks the certification").isFalse();
        mockMvc.perform(validationOf(challenge, professor)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INVALID"))
                .andExpect(jsonPath("$.diagnostics[?(@.code=='INV-006')].path").isNotEmpty());
        mockMvc.perform(get(CHALLENGES + "/" + challenge + "/content/status").headers(user(professor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.complete").value(false))
                .andExpect(jsonPath("$.missing[?(@=='TEMPLATE_VALIDATION_FAILED')]").isNotEmpty())
                .andExpect(jsonPath("$.validation_status").value("INVALID"));
    }

    @Test
    void aCleanTemplateIsCertifiedAfterTheValidationPasses() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challenge = createChallengeAs(professor);

        saveTemplate(challenge, professor, "");

        mockMvc.perform(validationOf(challenge, professor)).andExpect(status().isOk())
                .andExpect(jsonPath("$.error_count").value(0));
        assertThat(certified(challenge)).as("a valid template is certified after validating").isTrue();
        mockMvc.perform(get(CHALLENGES + "/" + challenge + "/content/status").headers(user(professor)))
                .andExpect(jsonPath("$.complete").value(true));
    }
}
