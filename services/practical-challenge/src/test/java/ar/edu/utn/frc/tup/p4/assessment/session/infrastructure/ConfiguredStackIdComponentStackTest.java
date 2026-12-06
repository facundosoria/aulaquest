package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKindPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.PublishedCompositionPort.PublishedComposition;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentMisconfiguredException;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackAvailabilityService;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackContractReader;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackSettings;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackTemplateSources;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A component of a frozen composition that names a stack takes its command, port and readiness from the stack
 * contract, and the session stack fails closed when the stack is unknown or unavailable in this deployment.
 */
class ConfiguredStackIdComponentStackTest {

    private static final String DIGEST = "sha256:" + "ab".repeat(32);

    private static final String JAVA = "app.assessment.stack.";

    private static final String CS = "app.assessment.stack.languages.csharp.";

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private static final AttemptEntity ATTEMPT = AttemptEntity.builder().id("a-1").build();

    private static final String DOCUMENT = """
            {"composition_version": 2, "catalog_version": 1, "components": [
              {"id": "api", "technology_id": "TECH", "runtime_ref": "TECH", "function": "BACKEND",
               "mode": "HTTP_SERVICE", "root": "ROOT",
               "tasks": [{"id": "run", "kind": "RUN"}, {"id": "test", "kind": "TEST"}],
               "depends_on": [], "tests": [], "stack_id": "STACK"}
            ]}
            """;

    @Configuration
    @Import(ConfiguredChallengeEnvironmentAdapter.class)
    static class Adapters {
    }

    private static PublishedCompositionPort frozen(String technology, String root, String stackId) {
        String text = DOCUMENT.replace("TECH", technology).replace("ROOT", root).replace("STACK", stackId);
        CompositionDocument document = CompositionParser.parsePublic(text.getBytes(StandardCharsets.UTF_8))
                .document();
        return attempt -> Optional.of(new PublishedComposition(UUID.randomUUID(), "f".repeat(64), document,
                Map.of("api", DIGEST)));
    }

    private static WebStackAvailabilityService webStacks(Map<String, WebStackSettings> settings) {
        try (InputStream in = ConfiguredStackIdComponentStackTest.class
                .getResourceAsStream("/fullstack/web-stacks-v1.json")) {
            var contract = WebStackContractReader.parse(in.readAllBytes());
            return new WebStackAvailabilityService(() -> contract, definition -> Optional.empty(),
                    new WebStackTemplateSources(settings::get, (repository, commit, organization) -> List.of()),
                    settings::get);
        } catch (IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    /**
     * A loaded contract whose spring-boot stack declares no Swagger UI route, which the reader refuses today: it
     * pins the emitter, not the reader, so a future contract version that makes the UI optional cannot make the
     * session stack advertise a route no stack declares.
     * @param settings settings of each stack id
     * @return the availability of that contract
     */
    private static WebStackAvailabilityService webStacksWithoutSwaggerUiPath(Map<String, WebStackSettings> settings) {
        WebStackContract.Commands commands = new WebStackContract.Commands(
                List.of("mvn", "-B", "-DskipTests", "package"), List.of("mvn", "-B", "test"),
                List.of("mvn", "-B", "spring-boot:run"));
        WebStackContract.Readiness readiness = new WebStackContract.Readiness("HTTP", "/actuator/health", 120);
        WebStackContract contract = new WebStackContract(1, List.of(new WebStackContract.Stack("spring-boot",
                "java", "spring_boot", "none", "HTTP_SERVICE", ".", 8080, commands, readiness, "/v3/api-docs",
                null, "java21-spring", "PLANNED")));
        return new WebStackAvailabilityService(() -> contract, definition -> Optional.empty(),
                new WebStackTemplateSources(settings::get, (repository, commit, organization) -> List.of()),
                settings::get);
    }

    private static Map<String, WebStackSettings> allOn() {
        return Map.of("spring-boot", new WebStackSettings(true, "java21-spring", "org/t", SHA),
                "spring-boot-jpa-h2", new WebStackSettings(true, "java21-spring", "org/t", SHA),
                "aspnet-core", new WebStackSettings(true, "dotnet10-mstest", "org/c", SHA));
    }

    private static ApplicationContextRunner deployment(PublishedCompositionPort published,
            Map<String, WebStackSettings> settings) {
        return deployment(published, webStacks(settings));
    }

    private static ApplicationContextRunner deployment(PublishedCompositionPort published,
            WebStackAvailabilityService stacks) {
        return new ApplicationContextRunner().withUserConfiguration(Adapters.class)
                .withBean(FrontendKindPort.class, () -> attempt -> FrontendKind.NONE)
                .withBean(PublishedCompositionPort.class, () -> published)
                .withBean(WebStackAvailabilityService.class, () -> stacks)
                .withPropertyValues(JAVA + "toolchain-alias=maven", JAVA + "image=maven@" + DIGEST,
                        JAVA + "http-port=9999", CS + "toolchain-alias=dotnet", CS + "image=dotnet@" + DIGEST);
    }

    private static Map<String, Object> stackOf(ApplicationContext context) {
        return context.getBean(ChallengeEnvironmentPort.class).stackOf(ATTEMPT);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> listOf(Map<String, Object> stack, String key) {
        return (List<Map<String, Object>>) stack.get(key);
    }

    @Test
    void aSpringBootComponentTakesCommandPortAndReadinessFromTheContractNotFromTheTechnologyGuess() {
        deployment(frozen("java", "api", "spring-boot"), allOn()).run(context -> {
            Map<String, Object> stack = stackOf(context);
            Map<String, Object> toolchain = listOf(stack, "toolchains").get(0);

            assertThat(stack).containsEntry("schema_version", 2);
            assertThat(toolchain).containsEntry("command", List.of("mvn", "-B", "spring-boot:run"))
                    .containsEntry("readiness", Map.of("kind", "HTTP", "path", "/actuator/health",
                            "timeout_sec", 120))
                    .containsEntry("host_publication", "AUTO").containsEntry("runner_profile", "maven");
            assertThat(listOf(stack, "ports")).containsExactly(Map.of("name", "api", "container_port", 8080,
                    "protocol", "tcp", "toolchain", "api", "preview", true));
        });
    }

    @Test
    void anHttpServiceComponentCarriesThePreviewRouteAndThePreviewPortOfWhicheverStackRunsIt() {
        for (String stackId : List.of("spring-boot", "spring-boot-jpa-h2")) {
            deployment(frozen("java", "api", stackId), allOn()).run(context -> {
                Map<String, Object> stack = stackOf(context);

                assertThat(listOf(stack, "toolchains").get(0)).containsEntry("preview_path",
                        "/swagger-ui/index.html");
                assertThat(listOf(stack, "ports")).containsExactly(Map.of("name", "api", "container_port", 8080,
                        "protocol", "tcp", "toolchain", "api", "preview", true));
            });
        }
    }

    @Test
    void aStackThatDeclaresNoSwaggerUiPathNeitherAdvertisesAPreviewPathNorMarksAPreviewPort() {
        deployment(frozen("java", "api", "spring-boot"), webStacksWithoutSwaggerUiPath(allOn())).run(context -> {
            Map<String, Object> stack = stackOf(context);

            assertThat(listOf(stack, "toolchains").get(0)).doesNotContainKey("preview_path");
            assertThat(listOf(stack, "ports")).containsExactly(Map.of("name", "api", "container_port", 8080,
                    "protocol", "tcp", "toolchain", "api"));
        });
    }

    @Test
    void anAspNetComponentCarriesTheDotnetRunArgvAndItsHealthProbe() {
        deployment(frozen("csharp", "api", "aspnet-core"), allOn()).run(context -> {
            Map<String, Object> toolchain = listOf(stackOf(context), "toolchains").get(0);

            assertThat(toolchain).containsEntry("command", List.of("dotnet", "run", "--project", "src/Exercise",
                            "--urls", "http://0.0.0.0:8080"))
                    .containsEntry("readiness", Map.of("kind", "HTTP", "path", "/health", "timeout_sec", 120))
                    .containsEntry("runner_profile", "dotnet");
        });
    }

    private static final String API_AND_WEB = """
            {"composition_version": 2, "catalog_version": 1, "components": [
              {"id": "api", "technology_id": "csharp", "runtime_ref": "csharp", "function": "BACKEND",
               "mode": "HTTP_SERVICE", "root": "api",
               "tasks": [{"id": "run", "kind": "RUN"}, {"id": "test", "kind": "TEST"}],
               "depends_on": [], "tests": [], "stack_id": "aspnet-core-efcore-sqlite"},
              {"id": "web", "technology_id": "javascript", "runtime_ref": "javascript", "function": "FRONTEND",
               "mode": "BROWSER_DEV_SERVER", "root": "web",
               "tasks": [{"id": "run", "kind": "RUN"}, {"id": "test", "kind": "TEST"}],
               "depends_on": [], "tests": [], "stack_id": "javascript-frontend"}
            ]}
            """;

    private static ApplicationContextRunner apiAndWebDeployment(WebStackAvailabilityService stacks) {
        return apiAndWebDeployment(stacks, "javascript-frontend");
    }

    private static ApplicationContextRunner apiAndWebDeployment(WebStackAvailabilityService stacks,
            String webStackId) {
        String text = API_AND_WEB.replace("\"stack_id\": \"javascript-frontend\"",
                "\"stack_id\": \"" + webStackId + "\"");
        CompositionDocument document = CompositionParser.parsePublic(text.getBytes(StandardCharsets.UTF_8))
                .document();
        PublishedCompositionPort published = attempt -> Optional.of(new PublishedComposition(UUID.randomUUID(),
                "f".repeat(64), document, Map.of("api", DIGEST, "web", DIGEST)));
        return deployment(published, stacks).withPropertyValues(
                "app.assessment.stack.languages.javascript.toolchain-alias=node",
                "app.assessment.stack.languages.javascript.image=node@" + DIGEST);
    }

    private static Map<String, WebStackSettings> apiAndFrontendOn() {
        return Map.of("aspnet-core-efcore-sqlite", new WebStackSettings(true, "dotnet10-mstest", "org/c", SHA),
                "javascript-frontend", new WebStackSettings(true, "node22-vitest", null, null));
    }

    @Test
    void anAvailableBrowserDevServerStackNeedsNoPortOrCommandOfItsOwn() {
        apiAndWebDeployment(webStacks(apiAndFrontendOn())).run(context -> {
            Map<String, Object> stack = stackOf(context);
            List<Map<String, Object>> toolchains = listOf(stack, "toolchains");

            assertThat(toolchains).extracting(toolchain -> toolchain.get("alias")).containsExactly("api", "web");
            assertThat(toolchains.get(0)).containsEntry("command", List.of("dotnet", "run", "--project",
                    "src/Exercise", "--urls", "http://0.0.0.0:8080"));
            assertThat(toolchains.get(1)).containsEntry("component",
                    Map.of("function", "FRONTEND", "mode", "BROWSER_DEV_SERVER"))
                    .doesNotContainKeys("readiness", "preview_path");
            assertThat(toolchains.get(1).get("command")).isNotNull();
            assertThat(listOf(stack, "ports")).extracting(port -> port.get("name")).containsExactly("api", "web");
        });
    }

    @Test
    void aBrowserDevServerStackThatDeclaresItsServerIsRunWithWhatTheContractDeclares() {
        WebStackContract.Stack api = new WebStackContract.Stack("aspnet-core-efcore-sqlite", "csharp", "aspnet_core",
                "efcore_sqlite", "HTTP_SERVICE", ".", 8080, new WebStackContract.Commands(List.of("dotnet", "build"),
                        List.of("dotnet", "test"), List.of("dotnet", "run", "--project", "src/Exercise", "--urls",
                                "http://0.0.0.0:8080")),
                new WebStackContract.Readiness("HTTP", "/health", 120), "/openapi/v1.json",
                "/swagger/index.html", "dotnet10-mstest", "PLANNED");
        WebStackContract.Stack frontend = new WebStackContract.Stack("javascript-frontend", "javascript", "none",
                "none", "BROWSER_DEV_SERVER", ".", 4321, new WebStackContract.Commands(List.of("npm", "run", "build"),
                        List.of("npm", "test"), List.of("npm", "run", "dev")),
                new WebStackContract.Readiness("HTTP", "/", 60), null, null, "node22-vitest", "PLANNED");
        WebStackContract contract = new WebStackContract(1, List.of(api, frontend));
        Map<String, WebStackSettings> settings = apiAndFrontendOn();
        WebStackAvailabilityService stacks = new WebStackAvailabilityService(() -> contract,
                definition -> Optional.empty(),
                new WebStackTemplateSources(settings::get, (repository, commit, organization) -> List.of()),
                settings::get);

        apiAndWebDeployment(stacks).run(context -> {
            Map<String, Object> stack = stackOf(context);
            Map<String, Object> web = listOf(stack, "toolchains").get(1);

            assertThat(web).containsEntry("command", List.of("npm", "run", "dev"))
                    .containsEntry("readiness", Map.of("kind", "HTTP", "path", "/", "timeout_sec", 60));
            assertThat(listOf(stack, "ports").get(1)).containsEntry("container_port", 4321);
        });
    }

    @Test
    void aBrowserDevServerStackThatTheContractDoesNotKnowFailsClosed() {
        apiAndWebDeployment(webStacks(apiAndFrontendOn()), "unknown-frontend").run(context ->
                assertThatThrownBy(() -> stackOf(context)).isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining("composition.components.web.stack_id"));
    }

    @Test
    void aBrowserDevServerStackThatIsNotAFrontendStackOfTheContractFailsClosed() {
        apiAndWebDeployment(webStacks(apiAndFrontendOn()), "aspnet-core-efcore-sqlite").run(context ->
                assertThatThrownBy(() -> stackOf(context)).isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining("composition.components.web.stack_id")
                        .hasMessageContaining("not a frontend stack"));
    }

    @Test
    void aBrowserDevServerStackTheDeploymentDidNotOptInToFailsClosed() {
        Map<String, WebStackSettings> apiOnly = Map.of("aspnet-core-efcore-sqlite",
                new WebStackSettings(true, "dotnet10-mstest", "org/c", SHA));
        apiAndWebDeployment(webStacks(apiOnly)).run(context ->
                assertThatThrownBy(() -> stackOf(context)).isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining("composition.components.web.stack_id")
                        .hasMessageContaining("STACK_NOT_ENABLED"));
    }

    @Test
    void aServerComponentWhoseStackDeclaresNoPortRunCommandOrReadinessStillFailsClosed() {
        WebStackContract incomplete = new WebStackContract(1, List.of(new WebStackContract.Stack(
                "aspnet-core-efcore-sqlite", "csharp", "aspnet_core", "efcore_sqlite", "HTTP_SERVICE", ".", null,
                null, null, null, null, "dotnet10-mstest", "PLANNED")));
        WebStackAvailabilityService stacks = new WebStackAvailabilityService(() -> incomplete,
                definition -> Optional.empty(),
                new WebStackTemplateSources(id -> new WebStackSettings(true, "dotnet10-mstest", "org/c", SHA),
                        (repository, commit, organization) -> List.of()),
                id -> new WebStackSettings(true, "dotnet10-mstest", "org/c", SHA));

        apiAndWebDeployment(stacks).run(context ->
                assertThatThrownBy(() -> stackOf(context)).isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining("composition.components.api.stack_id")
                        .hasMessageContaining("STACK_RUNTIME_INCOMPLETE"));
    }

    /**
     * A console component of the given technology, naming the given stack or none when it is {@code null}.
     * @param technology technology and runtime of the component
     * @param stackId stack the component names, {@code null} for none
     * @return the frozen composition holding that single console component
     */
    private static PublishedCompositionPort frozenConsole(String technology, String stackId) {
        String text = DOCUMENT.replace("\"HTTP_SERVICE\"", "\"CONSOLE\"").replace("TECH", technology)
                .replace("ROOT", "components/api");
        text = stackId == null ? text.replace(", \"stack_id\": \"STACK\"", "") : text.replace("STACK", stackId);
        CompositionDocument document = CompositionParser.parsePublic(text.getBytes(StandardCharsets.UTF_8))
                .document();
        return attempt -> Optional.of(new PublishedComposition(UUID.randomUUID(), "f".repeat(64), document,
                Map.of("api", DIGEST)));
    }

    private static ApplicationContextRunner consoleDeployment(PublishedCompositionPort published) {
        return deployment(published, allOn()).withPropertyValues(
                "app.assessment.stack.languages.javascript.toolchain-alias=node",
                "app.assessment.stack.languages.javascript.image=node@" + DIGEST,
                "app.assessment.stack.languages.typescript.toolchain-alias=node",
                "app.assessment.stack.languages.typescript.image=node@" + DIGEST);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> portsOf(Map<String, Object> stack) {
        return (List<Map<String, Object>>) stack.getOrDefault("ports", List.of());
    }

    @ParameterizedTest
    @CsvSource({"javascript, javascript-console", "typescript, typescript-console", "java, java-console",
        "csharp, csharp-console"})
    void aConsoleComponentNamingAConsoleStackRunsAsAConsoleWithoutAServer(String technology, String stackId) {
        consoleDeployment(frozenConsole(technology, stackId)).run(context -> {
            Map<String, Object> stack = stackOf(context);
            Map<String, Object> toolchain = listOf(stack, "toolchains").get(0);

            assertThat(toolchain).containsEntry("component", Map.of("function", "BACKEND", "mode", "CONSOLE"))
                    .doesNotContainKeys("command", "readiness", "preview_path", "host_publication");
            assertThat(portsOf(stack)).noneMatch(port -> "api".equals(port.get("toolchain")));
        });
    }

    @ParameterizedTest
    @CsvSource({"javascript, javascript-console", "typescript, typescript-console", "java, java-console",
        "csharp, csharp-console"})
    void aConsoleStackContributesNothingSoTheStackEqualsTheOneOfTheSameConsoleWithoutIt(String technology,
            String stackId) {
        List<Map<String, Object>> stacks = new ArrayList<>();
        consoleDeployment(frozenConsole(technology, null)).run(context -> stacks.add(stackOf(context)));
        consoleDeployment(frozenConsole(technology, stackId)).run(context -> stacks.add(stackOf(context)));

        assertThat(stacks).hasSize(2);
        assertThat(stacks.get(1)).isEqualTo(stacks.get(0));
    }

    @Test
    void aStackTheDeploymentNoLongerMakesAvailableFailsClosed() {
        deployment(frozen("java", "api", "spring-boot"), Map.of()).run(context ->
                assertThatThrownBy(() -> stackOf(context)).isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining("composition.components.api.stack_id")
                        .hasMessageContaining("STACK_NOT_ENABLED"));
    }

    @Test
    void anUnknownStackFailsClosed() {
        deployment(frozen("java", "api", "quarkus"), allOn()).run(context ->
                assertThatThrownBy(() -> stackOf(context)).isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining("composition.components.api.stack_id"));
    }

    @Test
    void withoutAStackContractInTheDeploymentItFailsClosedToo() {
        new ApplicationContextRunner().withUserConfiguration(Adapters.class)
                .withBean(FrontendKindPort.class, () -> attempt -> FrontendKind.NONE)
                .withBean(PublishedCompositionPort.class, () -> frozen("java", "api", "spring-boot"))
                .withPropertyValues(JAVA + "toolchain-alias=maven", JAVA + "image=maven@" + DIGEST)
                .run(context -> assertThatThrownBy(() -> stackOf(context))
                        .isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining("composition.components.api.stack_id"));
    }

    @Test
    void aStackComponentAtTheRepositoryRootIsRefusedBecauseDesktopMountsOnlyComponentFolders() {
        deployment(frozen("java", ".", "spring-boot"), allOn()).run(context ->
                assertThatThrownBy(() -> stackOf(context)).isInstanceOf(AssessmentMisconfiguredException.class)
                        .hasMessageContaining("repository root"));
    }

    @Test
    void aPairingBeforeTheBindingExistsStillGetsTheVersion2StackOfTheFrozenComposition() {
        PublishedCompositionPort frozen = frozen("java", "api", "spring-boot");
        PublishedCompositionPort beforeBinding = new PublishedCompositionPort() {
            @Override
            public Optional<PublishedComposition> publishedCompositionOf(AttemptEntity attempt) {
                return Optional.empty();
            }

            @Override
            public Optional<PublishedComposition> compositionToPairOf(AttemptEntity attempt) {
                return frozen.publishedCompositionOf(attempt);
            }
        };
        deployment(beforeBinding, allOn()).run(context -> {
            Map<String, Object> stack = stackOf(context);

            assertThat(stack).containsEntry("schema_version", 2);
            assertThat(listOf(stack, "toolchains").get(0)).containsEntry("component",
                    Map.of("function", "BACKEND", "mode", "HTTP_SERVICE"));
        });
    }
}
