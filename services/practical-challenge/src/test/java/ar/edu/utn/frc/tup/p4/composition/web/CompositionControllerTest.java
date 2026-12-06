package ar.edu.utn.frc.tup.p4.composition.web;

import ar.edu.utn.frc.tup.p4.composition.application.CompositionCapabilityService;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionValidationService;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingSuites;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.exceptions.EngineExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeExceptionHandler;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Role gate and emitted wire contract of the composition v2 authoring endpoints. */
@WebMvcTest(CompositionController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({EngineExceptionHandler.class, PracticalChallengeExceptionHandler.class, SecurityConfig.class,
        GatewayIdentityFilter.class, AuthzConfiguration.class})
class CompositionControllerTest {

    private static final String PATH = "/api/practical-challenge/technology-catalog";

    /** Matches a key that is not lowercase snake_case. */
    private static final Pattern NOT_SNAKE = Pattern.compile("\"[a-z0-9_]*[A-Z][A-Za-z0-9_]*\"\\s*:");

    @Autowired
    private MockMvc mockMvc;

    /** Real services over a deployment where every technology is configured. */
    @TestConfiguration
    @EnableWebSecurity
    static class Wiring {
        @Bean
        CompositionCapabilityService capabilityService() {
            return new CompositionCapabilityService(definition -> Optional.empty(), new CompositionLimits(6));
        }

        @Bean
        CompositionValidationService validationService(CompositionCapabilityService capabilityService) {
            CompositionValidationService service = new CompositionValidationService(capabilityService,
                    new CompositionLimits(6));
            service.setScoringSuites(new GradingSuites());
            return service;
        }
    }

    private static HttpHeaders user(String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, "20000000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ROLES, role);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }

    private static String body(String composition, String evaluation) {
        return body(composition, evaluation, null);
    }

    private static String body(String composition, String evaluation, String gradingYaml) {
        return "{\"composition_json\": \"" + escape(composition) + "\""
                + (evaluation == null ? "" : ", \"evaluation_json\": \"" + escape(evaluation) + "\"")
                + (gradingYaml == null ? "" : ", \"grading_yaml\": \"" + escape(gradingYaml) + "\"") + "}";
    }

    private static String escape(String text) {
        return text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", "\\r").replace("\n", "\\n");
    }

    @Test
    void aProfessorReadsTheCapabilitiesInSnakeCase() throws Exception {
        String json = mockMvc.perform(get(PATH + "/composition-capabilities").headers(user("PROFESSOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.document_version").value(2))
                .andExpect(jsonPath("$.max_components").value(6))
                .andExpect(jsonPath("$.max_http_services").value(1))
                .andExpect(jsonPath("$.publication").value("DISABLED_PENDING_SHARED_CONTRACT"))
                .andExpect(jsonPath("$.capabilities[?(@.technology_id=='java' && @.mode=='HTTP_SERVICE')].available")
                        .value(false))
                .andExpect(jsonPath("$.capabilities[?(@.technology_id=='java' && @.mode=='CONSOLE')].available")
                        .value(true))
                .andReturn().getResponse().getContentAsString();

        assertThat(NOT_SNAKE.matcher(json).find()).as(json).isFalse();
    }

    @Test
    void aSelectedComponentWithoutTestsAnswersPublishableWithASnakeCaseWarning() throws Exception {
        String composition = new String(getClass().getResourceAsStream("/composition/two-java-backends.json")
                .readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).replace("HTTP_SERVICE", "CONSOLE");
        String evaluation = "{\"composition_version\": 2, \"selected_components\": [\"api-b\"], \"components\": []}";

        String json = mockMvc.perform(post(PATH + "/composition/validate").headers(user("PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(body(composition, evaluation)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALID"))
                .andExpect(jsonPath("$.publishable").value(true))
                .andExpect(jsonPath("$.diagnostics").isEmpty())
                .andExpect(jsonPath("$.warnings[0].code").value("COMPONENT_NOT_SCORED"))
                .andExpect(jsonPath("$.warnings[0].component_id").value("api-b"))
                .andExpect(jsonPath("$.warnings[0].message").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        assertThat(NOT_SNAKE.matcher(json).find()).as(json).isFalse();
    }

    @Test
    void theStatelessVerdictWarnsFromTheGradingFileWhenTheEditorSendsIt() throws Exception {
        String composition = new String(getClass().getResourceAsStream("/composition/two-java-backends.json")
                .readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).replace("HTTP_SERVICE", "CONSOLE");
        String evaluation = "{\"composition_version\": 2, \"selected_components\": [\"api-b\"], \"components\": "
                + "[{\"component_id\": \"api-b\", \"hidden_tests\": [{\"id\": \"starter\", \"task\": \"test\", "
                + "\"path\": \"tests/components/api-b/StarterTest.java\"}]}]}";
        String withoutSuites = "schemaVersion: 1\nprofile: java21-junit\nsuites: []\n";

        // The declared hidden test alone satisfies the fallback the endpoint used before.
        mockMvc.perform(post(PATH + "/composition/validate").headers(user("PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(body(composition, evaluation)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.warnings").isEmpty());
        // With the descriptor no suite scores the component, so the professor is told.
        mockMvc.perform(post(PATH + "/composition/validate").headers(user("PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(body(composition, evaluation, withoutSuites)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publishable").value(true))
                .andExpect(jsonPath("$.warnings[0].code").value("COMPONENT_NOT_SCORED"))
                .andExpect(jsonPath("$.warnings[0].component_id").value("api-b"));
    }

    @Test
    void aStudentCannotReadCapabilitiesNorValidateAndAnonymousIsRefused() throws Exception {        mockMvc.perform(get(PATH + "/composition-capabilities").headers(user("STUDENT")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(PATH + "/composition/validate").headers(user("STUDENT"))
                .contentType(MediaType.APPLICATION_JSON).content(body("{}", null))).andExpect(status().isForbidden());
        mockMvc.perform(get(PATH + "/composition-capabilities")).andExpect(status().is4xxClientError());
    }

    @Test
    void theVerdictIsEmittedInSnakeCaseWithoutEchoingEitherFile() throws Exception {
        String composition = new String(getClass().getResourceAsStream("/composition/java-angular-v1-isomorphic.json").readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8);
        String json = mockMvc.perform(post(PATH + "/composition/validate").headers(user("PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(body(composition, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALID"))
                .andExpect(jsonPath("$.publishable").value(true))
                .andExpect(jsonPath("$.composition_sha256").isString())
                .andExpect(jsonPath("$.composition_canonical_sha256").isString())
                .andExpect(jsonPath("$.v1_projection.frontend_kind").value("ANGULAR"))
                .andExpect(jsonPath("$.diagnostics").isEmpty())
                .andReturn().getResponse().getContentAsString();

        assertThat(NOT_SNAKE.matcher(json).find()).as(json).isFalse();
        assertThat(json).doesNotContain("src/test/java");
    }

    @Test
    void anInvalidDraftAnswers200WithDiagnosticsNotAnError() throws Exception {
        mockMvc.perform(post(PATH + "/composition/validate").headers(user("PROFESSOR"))
                .contentType(MediaType.APPLICATION_JSON).content(body("{\"composition_version\": 2, \"x\": 1}", null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INVALID"))
                .andExpect(jsonPath("$.publishable").value(false))
                .andExpect(jsonPath("$.diagnostics[0].code").value("COMPOSITION_DOCUMENT_INVALID"))
                .andExpect(jsonPath("$.v1_projection").doesNotExist());
    }
}

