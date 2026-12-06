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

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Mirrors, as assertions, the rules Desktop's version 2 stack parser and composition starter apply
 * ({@code packages/contracts/src/stack.ts} and {@code packages/core/src/composition-runner.ts} of the Desktop
 * repository), so a stack Practical generates is one Desktop can parse and start. This is not a cross-repository
 * parser run: if Desktop changes its contract, this mirror must be updated by hand.
 */
class ComponentStackDesktopContractTest {

    private static final String DIGEST = "sha256:" + "ab".repeat(32);

    private static final String JAVA = "app.assessment.stack.";

    private static final String TS = "app.assessment.stack.languages.typescript.";

    private static final String JS = "app.assessment.stack.languages.javascript.";

    private static final String CS = "app.assessment.stack.languages.csharp.";

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private static final AttemptEntity ATTEMPT = AttemptEntity.builder().id("a-1").build();

    /** {@code COMPONENT_WORKDIR} of Desktop's stack.ts. */
    private static final Pattern COMPONENT_WORKDIR = Pattern.compile(
            "^/workspace/[A-Za-z0-9._-]+(?:/[A-Za-z0-9._-]+)*$");

    /** Toolchain keys Desktop's stack.ts accepts; {@code preview_path} is the route the preview opens. */
    private static final Set<String> TOOLCHAIN_KEYS = Set.of("alias", "image", "workdir", "kinds", "limits",
            "runner_profile", "component", "readiness", "depends_on", "host_publication", "tasks", "command",
            "preview_path");

    private static final Set<String> RUNNER_PROFILES = Set.of("maven", "node", "dotnet");

    private static final Set<String> SERVER_MODES = Set.of("HTTP_SERVICE", "BROWSER_DEV_SERVER");

    @Configuration
    @Import(ConfiguredChallengeEnvironmentAdapter.class)
    static class Adapters {
    }

    private static Map<String, Object> stackOf(String fixture) {
        return stackOf(fixture, null);
    }

    /**
     * The stack of a fixture whose components may name stacks of the contract.
     * @param fixture composition fixture under {@code /composition}
     * @param stacks availability of the stack contract, {@code null} when the deployment loads none
     * @return the stack the session exchange sends to Desktop
     */
    static Map<String, Object> stackOf(String fixture, WebStackAvailabilityService stacks) {
        CompositionDocument document;
        try (InputStream stream = ComponentStackDesktopContractTest.class
                .getResourceAsStream("/composition/" + fixture)) {
            document = CompositionParser.parsePublic(stream.readAllBytes()).document();
        } catch (IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
        Map<String, String> digests = new HashMap<>();
        document.components().forEach(component -> digests.put(component.id(), DIGEST));
        PublishedCompositionPort published = attempt -> Optional.of(
                new PublishedComposition(UUID.randomUUID(), "f".repeat(64), document, digests));
        List<Map<String, Object>> holder = new ArrayList<>();
        ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Adapters.class)
                .withBean(FrontendKindPort.class, () -> attempt -> FrontendKind.NONE)
                .withBean(PublishedCompositionPort.class, () -> published)
                .withPropertyValues(JAVA + "toolchain-alias=maven", JAVA + "image=maven@" + DIGEST,
                        JAVA + "http-port=8080", TS + "toolchain-alias=node", TS + "image=node@" + DIGEST,
                        JS + "toolchain-alias=node", JS + "image=node@" + DIGEST,
                        CS + "toolchain-alias=dotnet", CS + "image=dotnet@" + DIGEST);
        if (stacks != null) {
            runner = runner.withBean(WebStackAvailabilityService.class, () -> stacks);
        }
        runner.run(context -> holder.add(context.getBean(ChallengeEnvironmentPort.class).stackOf(ATTEMPT)));
        return holder.get(0);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> listOf(Map<String, Object> stack, String key) {
        return (List<Map<String, Object>>) stack.get(key);
    }

    /** The argv rule shared by {@code command} and a task command: 1 to 64 non-empty strings of 4096 at most. */
    private static boolean isValidArgv(Object command) {
        if (!(command instanceof List<?> argv) || argv.isEmpty() || argv.size() > 64) {
            return false;
        }
        return argv.stream().allMatch(arg -> arg instanceof String text && !text.isEmpty()
                && text.length() <= 4096);
    }

    /** The persisted RUN command Desktop's {@code persistedCommandOf} reads: {@code command} or a RUN task. */
    @SuppressWarnings("unchecked")
    private static Object persistedCommandOf(Map<String, Object> toolchain) {
        if (toolchain.containsKey("command")) {
            return toolchain.get("command");
        }
        return ((List<Map<String, Object>>) toolchain.getOrDefault("tasks", List.of())).stream()
                .filter(task -> "RUN".equals(task.get("kind"))).map(task -> task.get("command")).findFirst()
                .orElse(null);
    }

    @SuppressWarnings("unchecked")
    private static void assertDesktopAccepts(Map<String, Object> stack) {
        assertThat(stack.get("schema_version")).isEqualTo(2);
        assertThat(stack.keySet()).isSubsetOf("schema_version", "toolchains", "services", "ports", "network");
        List<Map<String, Object>> toolchains = listOf(stack, "toolchains");
        Set<String> aliases = new HashSet<>();
        for (Map<String, Object> toolchain : toolchains) {
            String alias = (String) toolchain.get("alias");
            assertThat(aliases.add(alias.toLowerCase())).as("alias %s is unique", alias).isTrue();
            assertThat(toolchain.keySet()).as(alias).isSubsetOf(TOOLCHAIN_KEYS);
            assertThat((String) toolchain.get("workdir")).as(alias).matches(COMPONENT_WORKDIR);
            assertThat(((String) toolchain.get("workdir")).split("/")).as(alias).doesNotContain(".", "..");
            assertThat(RUNNER_PROFILES).as(alias).contains((String) toolchain.get("runner_profile"));
            Map<String, Object> role = (Map<String, Object>) toolchain.get("component");
            String mode = (String) role.get("mode");
            boolean frontend = "FRONTEND".equals(role.get("function"));
            assertThat(frontend ? "BROWSER_DEV_SERVER".equals(mode) : !"BROWSER_DEV_SERVER".equals(mode))
                    .as("%s pairs function and mode", alias).isTrue();
            if (SERVER_MODES.contains(mode)) {
                // composition-runner.ts: a server component without a persisted RUN command is `missing-command`.
                Object command = persistedCommandOf(toolchain);
                assertThat(command).as("%s has a persisted RUN command", alias).isNotNull();
                assertThat(isValidArgv(command)).as("%s command is a valid argv", alias).isTrue();
                // run-request.ts: the Runner refuses a RUN the toolchain does not allow (`kind-not-allowed`).
                assertThat((List<String>) toolchain.get("kinds")).as(alias).contains("RUN");
            } else {
                assertThat(toolchain).as("%s runs as CONSOLE", alias)
                        .doesNotContainKeys("readiness", "host_publication");
            }
        }
        for (Map<String, Object> toolchain : toolchains) {
            for (Map<String, Object> dependency : (List<Map<String, Object>>) toolchain.getOrDefault(
                    "depends_on", List.of())) {
                assertThat(aliases).contains(((String) dependency.get("component_id")).toLowerCase());
            }
        }
        for (Map<String, Object> port : listOf(stack, "ports")) {
            assertThat(aliases).contains(((String) port.get("toolchain")).toLowerCase());
        }
    }

    @Test
    void aMixedCompositionYieldsAStackWhoseServerComponentsDesktopCanStart() {
        Map<String, Object> stack = stackOf("java-csharp-angular.json");

        assertDesktopAccepts(stack);
        List<Map<String, Object>> toolchains = listOf(stack, "toolchains");
        assertThat(toolchains.get(0)).containsEntry("command", List.of("mvn", "-B", "spring-boot:run"));
        assertThat(toolchains.get(1)).doesNotContainKey("command");
        assertThat(toolchains.get(2)).containsEntry("command",
                List.of("npm", "start", "--", "--host", "0.0.0.0", "--port", "4200"));
    }

    /**
     * The shipped stack contract with the server stacks of the production composition enabled.
     * @return availability of that contract in such a deployment
     */
    static WebStackAvailabilityService productionStacks() {
        Map<String, WebStackSettings> settings = Map.of(
                "spring-boot", new WebStackSettings(true, "java21-spring", "org/t", SHA),
                "aspnet-core", new WebStackSettings(true, "dotnet10-mstest", "org/c", SHA),
                "typescript-frontend", new WebStackSettings(true, "node22-vitest", null, null));
        try (InputStream in = ComponentStackDesktopContractTest.class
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
     * The stack of the production composition: two HTTP services, a browser dev server and a console that names a
     * console stack, each component naming its stack of the contract.
     * @return the stack the session exchange sends to Desktop for it
     */
    static Map<String, Object> productionShapeStack() {
        return stackOf("java-web-csharp-console-stacks.json", productionStacks());
    }

    @Test
    void theProductionShapeWithAConsoleThatNamesAConsoleStackIsAStackDesktopCanStart() {
        Map<String, Object> stack = productionShapeStack();

        assertDesktopAccepts(stack);
        List<Map<String, Object>> toolchains = listOf(stack, "toolchains");
        assertThat(toolchains).extracting(toolchain -> toolchain.get("alias"))
                .containsExactly("api", "web", "csharp-backend-aspnetco", "javascript-backend");
        assertThat(listOf(stack, "ports")).extracting(port -> port.get("toolchain"))
                .containsExactly("api", "web", "csharp-backend-aspnetco");
        assertThat(toolchains.get(3)).containsEntry("component", Map.of("function", "BACKEND", "mode", "CONSOLE"))
                .doesNotContainKeys("readiness", "command", "host_publication", "preview_path")
                .containsEntry("tasks", List.of(
                        Map.of("kind", "TEST", "command", List.of("npm", "test"))));
    }

    @Test
    void aCompositionOfTwoHttpServicesGivesEachItsOwnCommand() {
        Map<String, Object> stack = stackOf("two-java-backends.json");

        assertDesktopAccepts(stack);
        assertThat(listOf(stack, "toolchains")).allSatisfy(toolchain ->
                assertThat(toolchain).containsEntry("command", List.of("mvn", "-B", "spring-boot:run")));
    }

    @Test
    void theContractMirrorRefusesAServerWithoutACommandOrWithAWorkdirDesktopRejects() {
        Map<String, Object> stack = stackOf("java-csharp-angular.json");
        Map<String, Object> bare = new HashMap<>(listOf(stack, "toolchains").get(0));
        bare.remove("command");
        bare.remove("tasks");

        assertThat(persistedCommandOf(bare)).isNull();
        assertThat(isValidArgv(List.of(""))).isFalse();
        assertThat(isValidArgv(List.of())).isFalse();
        assertThat(COMPONENT_WORKDIR.matcher("/workspace/components/mi api").matches()).isFalse();
        assertThat(persistedCommandOf(Map.of("tasks", List.of(Map.of("kind", "RUN", "command", List.of("x"))))))
                .isEqualTo(List.of("x"));
    }
}
