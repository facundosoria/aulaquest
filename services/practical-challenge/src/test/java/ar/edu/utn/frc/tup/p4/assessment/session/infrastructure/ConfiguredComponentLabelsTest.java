package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKindPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort.PublishedComposition;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackAvailabilityService;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackContractReader;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackSettings;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackTemplateSources;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The optional descriptive members of a version 2 component toolchain are snake_case, present only when known,
 * and sent only when the deployment turns them on: with the setting off the stack is exactly the previous one.
 */
class ConfiguredComponentLabelsTest {

    private static final String DIGEST = "sha256:" + "ab".repeat(32);

    private static final String SETTING = "app.assessment.stack.component-labels.enabled";

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private static final String NAMED = "\"display_name\": \"Orders API\",";

    private static final AttemptEntity ATTEMPT = AttemptEntity.builder().id("a-1").build();

    private static final String DOCUMENT = """
            {"composition_version": 2, "catalog_version": 1, "components": [
              {"id": "api", "technology_id": "java", "runtime_ref": "java", "function": "BACKEND",
               "mode": "HTTP_SERVICE", "root": "api", DISPLAY
               "tasks": [{"id": "run", "kind": "RUN"}, {"id": "test", "kind": "TEST"}],
               "depends_on": [], "tests": [], "stack_id": "spring-boot"}
            ]}
            """;

    @Configuration
    @Import(ConfiguredChallengeEnvironmentAdapter.class)
    static class Adapters {
    }

    private static ApplicationContextRunner deployment(String display, String... properties) {
        String text = DOCUMENT.replace("DISPLAY", display);
        CompositionDocument document = CompositionParser.parsePublic(text.getBytes(StandardCharsets.UTF_8))
                .document();
        PublishedCompositionPort published = attempt -> Optional.of(new PublishedComposition(UUID.randomUUID(),
                "f".repeat(64), document, Map.of("api", DIGEST)));
        WebStackAvailabilityService stacks = availability(Map.of("spring-boot",
                new WebStackSettings(true, "java21-spring", "org/t", SHA)));
        return new ApplicationContextRunner().withUserConfiguration(Adapters.class)
                .withBean(FrontendKindPort.class, () -> attempt -> FrontendKind.NONE)
                .withBean(PublishedCompositionPort.class, () -> published)
                .withBean(WebStackAvailabilityService.class, () -> stacks)
                .withPropertyValues("app.assessment.stack.toolchain-alias=maven",
                        "app.assessment.stack.image=maven@" + DIGEST, "app.assessment.stack.http-port=9999")
                .withPropertyValues(properties);
    }

    private static WebStackAvailabilityService availability(Map<String, WebStackSettings> settings) {
        try (InputStream in = ConfiguredComponentLabelsTest.class.getResourceAsStream("/fullstack/web-stacks-v1.json")) {
            var contract = WebStackContractReader.parse(in.readAllBytes());
            return new WebStackAvailabilityService(() -> contract, definition -> Optional.empty(),
                    new WebStackTemplateSources(settings::get, (repository, commit, organization) -> List.of()),
                    settings::get);
        } catch (IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    private static Map<String, Object> stackOf(ApplicationContext context) {
        return context.getBean(ChallengeEnvironmentPort.class).stackOf(ATTEMPT);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> toolchainOf(ApplicationContext context) {
        return ((List<Map<String, Object>>) stackOf(context).get("toolchains")).get(0);
    }

    private static String jsonOf(ApplicationContext context) {
        try {
            return new ObjectMapper().writeValueAsString(stackOf(context));
        } catch (JsonProcessingException unwritable) {
            throw new IllegalStateException(unwritable);
        }
    }

    @Test
    void withTheSettingOnEveryKnownMemberIsSentInSnakeCase() {
        deployment(NAMED, SETTING + "=true").run(context -> {
            Map<String, Object> toolchain = toolchainOf(context);

            assertThat(toolchain).containsEntry("display_name", "Orders API")
                    .containsEntry("technology_id", "java").containsEntry("framework", "spring_boot")
                    .containsEntry("api", Map.of("openapi_path", "/v3/api-docs"));
            assertThat(jsonOf(context)).contains("\"display_name\":\"Orders API\"",
                    "\"api\":{\"openapi_path\":\"/v3/api-docs\"}");
            assertThat(toolchain.keySet()).allMatch(key -> key.matches("[a-z0-9_]+"));
        });
    }

    @Test
    void withTheSettingOnAMissingNameIsOmittedNotSentAsNull() {
        deployment("", SETTING + "=true").run(context -> {
            Map<String, Object> toolchain = toolchainOf(context);

            assertThat(toolchain).doesNotContainKey("display_name").containsKey("technology_id");
            assertThat(toolchain.values()).doesNotContainNull();
        });
    }

    @Test
    void withTheSettingOffOrAbsentTheStackIsByteForByteThePreviousOne() {
        String[] baseline = new String[1];
        deployment("").run(context -> baseline[0] = jsonOf(context));

        deployment(NAMED).run(context -> {
            assertThat(jsonOf(context)).isEqualTo(baseline[0]);
            assertThat(toolchainOf(context)).doesNotContainKeys("display_name", "technology_id", "framework", "api");
        });
        deployment(NAMED, SETTING + "=false").run(context -> assertThat(jsonOf(context)).isEqualTo(baseline[0]));
    }
}
