package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.exceptions.EngineExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeExceptionHandler;
import ar.edu.utn.frc.tup.p4.services.PracticalTechnologyCatalogService;
import ar.edu.utn.frc.tup.p4.services.TechnologySelectionResolver;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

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
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The real catalog, serialized by the real HTTP stack: every key the route emits is snake_case, so the
 * metadata record relocation behind the catalog cannot hide a naming regression behind a mocked service.
 */
@WebMvcTest(PracticalTechnologyCatalogController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({EngineExceptionHandler.class, PracticalChallengeExceptionHandler.class, SecurityConfig.class,
    GatewayIdentityFilter.class,
    PracticalTechnologyCatalogWireTest.RealCatalog.class})
class PracticalTechnologyCatalogWireTest {

    private static final Pattern SNAKE_CASE = Pattern.compile("[a-z][a-z0-9]*(_[a-z0-9]+)*");

    @Autowired
    private MockMvc mockMvc;

    /** Wires the real service over the real toolchain modules, with JavaScript and TypeScript switched on. */
    @TestConfiguration
    @EnableWebSecurity
    static class RealCatalog {
        @Bean
        PracticalTechnologyCatalogService realCatalog() {
            ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule(),
                    new JavaScriptToolchainModule(), new TypeScriptToolchainModule(), new CSharpToolchainModule()),
                    ToolchainProperties.from(new MockEnvironment()
                            .withProperty("app.toolchain.javascript.enabled", "true")
                            .withProperty("app.toolchain.typescript.enabled", "true")));
            return new PracticalTechnologyCatalogService(registry, SqlFeature.disabled());
        }

        @Bean
        TechnologySelectionResolver realResolver(PracticalTechnologyCatalogService catalog) {
            return new TechnologySelectionResolver(catalog);
        }
    }

    private JsonNode resolve(String body, int expectedStatus) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, "user-1");
        headers.add(IdentityHeaders.USER_ROLES, "PROFESSOR");
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        String json = mockMvc.perform(post("/api/practical-challenge/technology-catalog/composition")
                        .headers(headers).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expectedStatus)).andReturn().getResponse().getContentAsString();
        return new ObjectMapper().readTree(json);
    }

    @Test
    void theResolverAnswersEveryStatusWithSnakeCaseKeysAndTheSameBodyForAnyOrder() throws Exception {
        JsonNode resolved = resolve("{\"technologies\":[\"javascript\"],\"execution_function\":\"BACKEND\"}", 200);
        JsonNode clarification = resolve("{\"technologies\":[\"javascript\"]}", 200);
        JsonNode unsupported = resolve("{\"technologies\":[\"java\",\"angular\",\"typescript\"]}", 200);

        assertThat(resolved.get("status").asText()).isEqualTo("RESOLVED");
        assertThat(resolved.get("language").asText()).isEqualTo("JAVASCRIPT");
        assertThat(resolved.get("frontend_kind").asText()).isEqualTo("NONE");
        assertThat(resolved.get("composition_version").asInt()).isEqualTo(1);
        assertThat(resolved.get("execution_function").asText()).isEqualTo("BACKEND");
        assertThat(clarification.get("status").asText()).isEqualTo("NEEDS_CLARIFICATION");
        assertThat(clarification.get("questions").get(0).get("options")).hasSize(2);
        assertThat(unsupported.get("unsupported_reason").asText()).isEqualTo("single_frontend_only");
        List<String> keys = new ArrayList<>();
        for (JsonNode answer : List.of(resolved, clarification, unsupported)) {
            collectKeys(answer, keys);
        }
        assertThat(keys).contains("catalog_version", "frontend_kind", "composition_version", "execution_function",
                "unsupported_reason");
        assertThat(keys).allMatch(key -> SNAKE_CASE.matcher(key).matches());
        assertThat(resolve("{\"technologies\":[\"typescript\",\"angular\",\"java\"]}", 200)).isEqualTo(unsupported);
    }

    @Test
    void theResolverDoesNotPersistAndAnUnknownTechnologyIsABadRequestWithAStableCode() throws Exception {
        JsonNode error = resolve("{\"technologies\":[\"java\",\"cobol\"]}", 400);

        assertThat(error.get("code").asText()).isEqualTo("TECHNOLOGY_UNKNOWN");
        assertThat(resolve("{\"technologies\":[]}", 400).get("code").asText())
                .isEqualTo("TECHNOLOGY_SELECTION_INVALID");
        assertThat(resolve("{\"technologies\":[\"java\"],\"composition_version\":9}", 400).get("code").asText())
                .isEqualTo("COMPOSITION_VERSION_UNSUPPORTED");
    }

    private JsonNode catalog(String role) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, "user-1");
        headers.add(IdentityHeaders.USER_ROLES, role);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        String body = mockMvc.perform(get("/api/practical-challenge/technology-catalog").headers(headers))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return new ObjectMapper().readTree(body);
    }

    private static void collectKeys(JsonNode node, List<String> keys) {
        node.fieldNames().forEachRemaining(keys::add);
        node.forEach(child -> collectKeys(child, keys));
    }

    @Test
    void everyKeyOfTheRealCatalogIsSnakeCase() throws Exception {
        List<String> keys = new ArrayList<>();
        collectKeys(catalog("PROFESSOR"), keys);

        assertThat(keys).contains("catalog_version", "execution_roles", "availability_reason", "display_name",
                "default_file", "available_frontend_kinds", "applicable_dimensions", "available_style_checks",
                "default_style_checks", "challenge_types", "challenge_type", "frontend_kind");
        assertThat(keys).allMatch(key -> SNAKE_CASE.matcher(key).matches());
    }

    @Test
    void theRealCatalogCarriesMetadataForAvailableLanguagesAndNothingForTheUnavailableOnes() throws Exception {
        JsonNode technologies = catalog("STUDENT").get("technologies");
        assertThat(technologies).hasSize(7);
        for (JsonNode entry : technologies) {
            String id = entry.get("id").asText();
            boolean available = entry.get("available").asBoolean();
            boolean language = !entry.get("language").isNull() && entry.get("framework").isNull();
            assertThat(entry.get("extensions").isEmpty()).as(id).isEqualTo(!(available && language));
            assertThat(entry.get("evaluation").isNull()).as(id).isEqualTo(!(available && language));
            assertThat(entry.get("availability_reason").isNull()).as(id).isEqualTo(available);
        }
    }

    @Test
    void theRealCatalogPublishesEveryCreatableCombinationOfAnAvailableLanguageAndNoOtherEntry() throws Exception {
        for (JsonNode entry : catalog("PROFESSOR").get("technologies")) {
            boolean language = entry.get("available").asBoolean() && !entry.get("language").isNull()
                    && entry.get("framework").isNull();
            String id = entry.get("id").asText();
            boolean switchedOff = id.equals("csharp") || id.equals("sql-query");
            assertThat(entry.get("challenge_types").isEmpty()).as(id).isEqualTo(!language || switchedOff);
            for (JsonNode combination : entry.get("challenge_types")) {
                assertThat(combination.get("available").asBoolean()).isEqualTo(
                        combination.get("availability_reason").isNull());
                if (!entry.get("id").asText().equals("java")) {
                    assertThat(combination.get("frontend_kind").asText()).isEqualTo("none");
                }
            }
        }
    }
}
