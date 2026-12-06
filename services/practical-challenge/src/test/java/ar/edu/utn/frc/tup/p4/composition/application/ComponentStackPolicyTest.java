package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Task;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.domain.TaskKind;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class ComponentStackPolicyTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private static ComponentStackPolicy policy(Map<String, WebStackSettings> settings) {
        return new ComponentStackPolicy(new WebStackAvailabilityService(
                WebStackAvailabilityServiceTestSupport::contract, definition -> Optional.empty(),
                new WebStackTemplateSources(settings::get, (repository, commit, organization) -> List.of()),
                settings::get));
    }

    private static ComponentStackPolicy enabled() {
        return policy(Map.of("spring-boot", new WebStackSettings(true, "java21-spring", "org/t", SHA),
                "aspnet-core", new WebStackSettings(true, "dotnet10-mstest", "org/c", SHA)));
    }

    private static ComponentStackPolicy policy(WebStackContract contract, Map<String, WebStackSettings> settings) {
        return new ComponentStackPolicy(new WebStackAvailabilityService(() -> contract, definition -> Optional.empty(),
                new WebStackTemplateSources(settings::get, (repository, commit, organization) -> List.of()),
                settings::get));
    }

    private static String fixture() {
        try (InputStream in = ComponentStackPolicyTest.class.getResourceAsStream("/fullstack/web-stacks-v1.json")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static Component component(String id, String technology, ExecutionFunction function,
            ExecutionMode mode, String stackId) {
        return new Component(id, technology, technology, function, mode, "components/" + id,
                List.of(new Task("run", TaskKind.RUN)),
                List.of(), List.of(), stackId, null);
    }

    private static List<CompositionDiagnostic> problems(ComponentStackPolicy policy, Component... components) {
        return policy.problems(new CompositionDocument(2, 1, List.of(components)));
    }

    private static Component spring(String stackId) {
        return component("api", "java", ExecutionFunction.BACKEND, ExecutionMode.HTTP_SERVICE, stackId);
    }

    @Test
    void aCompositionWithoutStackIdsHasNoStackProblemsEvenWithoutAContract() {
        Component console = component("api", "java", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE, null);

        assertThat(problems(enabled(), console)).isEmpty();
        assertThat(problems(new ComponentStackPolicy(null), console)).isEmpty();
    }

    @Test
    void anAvailableStackThatMatchesTheComponentIsAccepted() {
        assertThat(problems(enabled(), spring("spring-boot"))).isEmpty();
    }

    @Test
    void anUnknownStackIdIsRefusedWithoutFallingBackToANearbyStack() {
        assertThat(problems(enabled(), spring("spring-boot-mongo")))
                .extracting(CompositionDiagnostic::code).containsExactly("STACK_ID_UNKNOWN");
    }

    @Test
    void aLegacyConsoleStackIsAcceptedOnAConsoleComponentOfItsTechnologyAndRefusedOnAnother() {
        Component console = component("api", "java", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE, "java-console");
        Component wrong = component("tool", "csharp", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE, "java-console");

        assertThat(problems(enabled(), console)).isEmpty();
        assertThat(problems(enabled(), wrong)).extracting(CompositionDiagnostic::code)
                .containsExactly("STACK_TECHNOLOGY_MISMATCH");
    }

    @Test
    void aServiceStackThisBuildCannotResolveIsUnavailableInsteadOfPublishable() {
        WebStackContract notResolvable = WebStackContractReader.parse(
                fixture().replace("\"spring_boot\"", "\"quarkus\"").getBytes(StandardCharsets.UTF_8));

        List<CompositionDiagnostic> problems = problems(policy(notResolvable, Map.of()),
                component("api", "java", ExecutionFunction.BACKEND, ExecutionMode.HTTP_SERVICE, "spring-boot"));

        assertThat(problems).extracting(CompositionDiagnostic::code).containsExactly("STACK_UNAVAILABLE");
    }

    @Test
    void aFrontendStackThisBuildCannotResolveIsToleratedBecauseTheBackDoesNotRunIt() {
        WebStackContract notResolvable = WebStackContractReader.parse(
                fixture().replace("\"spring_boot\"", "\"quarkus\"").getBytes(StandardCharsets.UTF_8));

        List<CompositionDiagnostic> problems = problems(policy(notResolvable, Map.of()),
                component("api", "java", ExecutionFunction.FRONTEND, ExecutionMode.BROWSER_DEV_SERVER, "spring-boot"));

        assertThat(problems).extracting(CompositionDiagnostic::code)
                .doesNotContain("STACK_UNAVAILABLE");
    }

    @Test
    void technologyModeAndFunctionMustBeThoseOfTheStack() {
        Component csharp = component("api", "csharp", ExecutionFunction.BACKEND, ExecutionMode.HTTP_SERVICE,
                "spring-boot");
        Component console = component("api", "java", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE, "spring-boot");
        Component frontend = component("api", "java", ExecutionFunction.FRONTEND, ExecutionMode.BROWSER_DEV_SERVER,
                "spring-boot");

        assertThat(problems(enabled(), csharp)).extracting(CompositionDiagnostic::code)
                .containsExactly("STACK_TECHNOLOGY_MISMATCH");
        assertThat(problems(enabled(), console)).extracting(CompositionDiagnostic::code)
                .containsExactly("STACK_MODE_MISMATCH");
        assertThat(problems(enabled(), frontend)).extracting(CompositionDiagnostic::code)
                .contains("STACK_FUNCTION_MISMATCH");
    }

    @Test
    void aStackTheDeploymentDoesNotMakeAvailableBlocksWithItsReason() {
        List<CompositionDiagnostic> off = problems(policy(Map.of()), spring("spring-boot"));

        assertThat(off).hasSize(1);
        assertThat(off.get(0).code()).isEqualTo("STACK_UNAVAILABLE");
        assertThat(off.get(0).componentId()).isEqualTo("api");
        assertThat(off.get(0).message()).startsWith("STACK_NOT_ENABLED");
    }

    @Test
    void twoHttpServicesWithStacksAreUnavailableBecauseMultiServiceGradingIsUnproven() {
        Component api = spring("spring-boot");
        Component other = component("billing", "csharp", ExecutionFunction.BACKEND, ExecutionMode.HTTP_SERVICE,
                "aspnet-core");

        List<CompositionDiagnostic> found = problems(enabled(), api, other);

        assertThat(found).extracting(CompositionDiagnostic::code).containsOnly("STACK_MULTI_SERVICE_UNAVAILABLE");
        assertThat(found).extracting(CompositionDiagnostic::componentId).containsExactly("api", "billing");
        List<Component> one = new ArrayList<>(List.of(api));
        assertThat(problems(enabled(), one.toArray(new Component[0]))).isEmpty();
    }

    @Test
    void aBackendWithoutAStackCountsWhenItRunsAsAnHttpService() {
        Component other = component("billing", "csharp", ExecutionFunction.BACKEND, ExecutionMode.HTTP_SERVICE, null);
        Component third = component("orders", "java", ExecutionFunction.BACKEND, ExecutionMode.HTTP_SERVICE, null);

        List<CompositionDiagnostic> mixed = problems(enabled(), spring("spring-boot"), other);
        List<CompositionDiagnostic> noStack = problems(new ComponentStackPolicy(null), other, third);

        assertThat(mixed).extracting(CompositionDiagnostic::code).containsOnly("STACK_MULTI_SERVICE_UNAVAILABLE");
        assertThat(mixed).extracting(CompositionDiagnostic::componentId).containsExactly("api", "billing");
        assertThat(noStack).extracting(CompositionDiagnostic::code).containsOnly("STACK_MULTI_SERVICE_UNAVAILABLE");
        assertThat(noStack).extracting(CompositionDiagnostic::componentId).containsExactly("billing", "orders");
    }

    @Test
    void aConsoleBackendAndAFrontendAreNotHttpServices() {
        Component console = component("batch", "java", ExecutionFunction.BACKEND, ExecutionMode.CONSOLE, null);
        Component web = component("web", "typescript", ExecutionFunction.FRONTEND, ExecutionMode.BROWSER_DEV_SERVER, null);

        assertThat(problems(enabled(), spring("spring-boot"), console, web)).isEmpty();
    }

    @Test
    void theLimitOfHttpServicesIsConfigurable() {
        Component other = component("billing", "csharp", ExecutionFunction.BACKEND, ExecutionMode.HTTP_SERVICE, null);
        Component third = component("orders", "java", ExecutionFunction.BACKEND, ExecutionMode.HTTP_SERVICE, null);
        ComponentStackPolicy two = new ComponentStackPolicy(null, 2);

        assertThat(problems(two, other, third)).isEmpty();
        assertThat(problems(two, other, third, component("stock", "java", ExecutionFunction.BACKEND,
                ExecutionMode.HTTP_SERVICE, null))).extracting(CompositionDiagnostic::code)
                .containsOnly("STACK_MULTI_SERVICE_UNAVAILABLE");
    }

    @Test
    void withoutAContractEveryStackIdIsRefusedAsUnavailable() {
        assertThat(problems(new ComponentStackPolicy(null), spring("spring-boot")))
                .extracting(CompositionDiagnostic::code).containsExactly("STACK_UNAVAILABLE");
    }

    @Test
    void aMalformedStackIdIsLeftToTheStructuralValidator() {
        assertThat(problems(enabled(), spring("Not A Stack"))).isEmpty();
    }

    @Test
    void aStackComponentMustLiveInItsOwnComponentsFolder() {
        for (String root : List.of(".", "api", "components", "components/other", "components/api/", "src/api")) {
            Component misplaced = new Component("api", "java", "java", ExecutionFunction.BACKEND,
                    ExecutionMode.HTTP_SERVICE, root, List.of(new Task("run", TaskKind.RUN)), List.of(), List.of(),
                    "spring-boot", null);

            assertThat(problems(enabled(), misplaced)).extracting(CompositionDiagnostic::code)
                    .as(root).containsExactly("STACK_ROOT_MISMATCH");
        }
        assertThat(problems(enabled(), spring("spring-boot"))).isEmpty();
    }

    @Test
    void theRootRuleDoesNotApplyToAComponentWithoutAStack() {
        Component legacy = new Component("api", "java", "java", ExecutionFunction.BACKEND,
                ExecutionMode.CONSOLE, ".", List.of(new Task("run", TaskKind.RUN)), List.of(), List.of(), null, null);

        assertThat(problems(enabled(), legacy)).isEmpty();
    }

    /** The published contract plus a frontend stack this build cannot run yet. */
    private static WebStackContract withAFrontendStack() {
        List<WebStackContract.Stack> stacks = new ArrayList<>(
                WebStackAvailabilityServiceTestSupport.contract().stacks());
        stacks.add(new WebStackContract.Stack("angular-ui", "angular", "none", "none", "BROWSER_DEV_SERVER",
                null, null, null, null, null, null, "node20-vitest", "PLANNED"));
        return new WebStackContract(1, stacks);
    }

    private static Component frontend(String stackId) {
        return new Component("web", "angular", "node", ExecutionFunction.FRONTEND,
                ExecutionMode.BROWSER_DEV_SERVER, "components/web", List.of(new Task("run", TaskKind.RUN)),
                List.of(), List.of(), stackId, null);
    }

    @Test
    void aStackOfAFrontendModeAcceptsAFrontendComponent() {
        WebStackContract contract = withAFrontendStack();
        ComponentStackPolicy frontendPolicy = new ComponentStackPolicy(new WebStackAvailabilityService(
                () -> contract, definition -> Optional.empty(),
                new WebStackTemplateSources(id -> null, (repository, commit, organization) -> List.of()),
                id -> null));

        assertThat(problems(frontendPolicy, frontend("angular-ui"))).isEmpty();
        assertThat(problems(frontendPolicy, component("web", "angular", ExecutionFunction.BACKEND,
                ExecutionMode.HTTP_SERVICE, "angular-ui"))).extracting(CompositionDiagnostic::code)
                .contains("STACK_MODE_MISMATCH", "STACK_FUNCTION_MISMATCH");
    }
}

