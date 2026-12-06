package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.Chosen;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldProposal;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner.Stack;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner.StackChoice;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Task;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.domain.TaskKind;
import ar.edu.utn.frc.tup.p4.composition.domain.V1Projection;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * JavaScript and TypeScript frontends declare {@code run} and {@code test} with their frontend stack, so the Sandbox Vitest runner can grade
 * them; an Angular frontend keeps {@code run} only until a runner grades it. Backends are unchanged.
 */
class FrontendTestTaskTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private static final Set<String> PATHS = Set.of("pom.xml", "frontend/package.json");

    private static ComponentStackPolicy policy(boolean frontendStacks) {
        Map<String, WebStackSettings> settings = new HashMap<>();
        settings.put("spring-boot", new WebStackSettings(true, "java21-spring", "org/spring", SHA));
        if (frontendStacks) {
            settings.put("typescript-frontend", new WebStackSettings(true, "node22-vitest", null, null));
            settings.put("javascript-frontend", new WebStackSettings(true, "node22-vitest", null, null));
        }
        return new ComponentStackPolicy(new WebStackAvailabilityService(
                WebStackAvailabilityServiceTestSupport::contract, definition -> Optional.empty(),
                new WebStackTemplateSources(settings::get, (repository, commit, organization) -> List.of()),
                settings::get));
    }

    private static CompositionDocument derive(FrontendKind kind, String stackId, ComponentStackPolicy policy) {
        ScaffoldProposal proposal = new InitialCompositionPlanner(new CompositionLimits(6)).plan(
                new Stack(ProgrammingLanguage.JAVA, kind, null), 1,
                part -> Optional.of(new Chosen("java".equals(part.technologyId()) ? "java" : "node", part.mode())),
                null, PATHS,
                (technology, function) -> "java".equals(technology) ? List.of("pom.xml") : List.of("package.json"),
                new StackChoice(stackId, policy::problems));
        assertThat(proposal.diagnostics()).isEmpty();
        return CompositionParser.parsePublic(proposal.files().get(0).content().getBytes(StandardCharsets.UTF_8))
                .document();
    }

    private static List<TaskKind> kinds(Component component) {
        return component.tasks().stream().map(Task::kind).toList();
    }

    @Test
    void aDerivedJavaScriptOrTypeScriptFrontendWithoutAStackKeepsRunOnlyAndStaysVersionOne() {
        for (FrontendKind kind : List.of(FrontendKind.JAVASCRIPT, FrontendKind.TYPESCRIPT)) {
            CompositionDocument document = derive(kind, null, policy(true));

            assertThat(kinds(document.components().get(0))).containsExactly(TaskKind.RUN, TaskKind.TEST);
            assertThat(kinds(document.components().get(1))).as(kind.name()).containsExactly(TaskKind.RUN);
            assertThat(document.components().get(1).stackId()).isNull();
            assertThat(V1Projection.of(document).compatible()).isTrue();
        }
    }

    @Test
    void aDerivedJavaScriptOrTypeScriptFrontendWithItsFrontendStackDeclaresATestTask() {
        for (FrontendKind kind : List.of(FrontendKind.JAVASCRIPT, FrontendKind.TYPESCRIPT)) {
            Component web = derive(kind, "spring-boot", policy(true)).components().get(1);

            assertThat(web.stackId()).isEqualTo(kind.name().toLowerCase(java.util.Locale.ROOT) + "-frontend");
            assertThat(kinds(web)).as(kind.name()).containsExactly(TaskKind.RUN, TaskKind.TEST);
        }
    }

    @Test
    void aDerivedAngularFrontendKeepsRunOnly() {
        CompositionDocument document = derive(FrontendKind.ANGULAR, null, policy(true));

        assertThat(kinds(document.components().get(1))).containsExactly(TaskKind.RUN);
    }

    @Test
    void aFrontendBesideAStackedBackendCarriesItsFrontendStackOnlyWhenItIsAvailable() {
        assertThat(derive(FrontendKind.TYPESCRIPT, "spring-boot", policy(true)).components().get(1).stackId())
                .isEqualTo("typescript-frontend");
        assertThat(derive(FrontendKind.TYPESCRIPT, "spring-boot", policy(false)).components().get(1).stackId())
                .isNull();
        assertThat(derive(FrontendKind.ANGULAR, "spring-boot", policy(true)).components().get(1).stackId())
                .isNull();
    }

    @Test
    void aGradableFrontendGetsAStarterUnderTheHiddenFolderOfItsTemplate() {
        Component javascript = new Component("shop", "javascript", "node", ExecutionFunction.FRONTEND,
                ExecutionMode.BROWSER_DEV_SERVER, "shop", List.of(new Task("run", TaskKind.RUN),
                        new Task("test", TaskKind.TEST)), List.of(), List.of(), "javascript-frontend", null);
        Component typescript = new Component("shop", "typescript", "node", ExecutionFunction.FRONTEND,
                ExecutionMode.BROWSER_DEV_SERVER, "shop", javascript.tasks(), List.of(), List.of(),
                "typescript-frontend", null);
        Component unstacked = new Component("shop", "javascript", "node", ExecutionFunction.FRONTEND,
                ExecutionMode.BROWSER_DEV_SERVER, "shop", javascript.tasks(), List.of(), List.of(), null, null);
        Component backend = new Component("orders", "javascript", "node", ExecutionFunction.BACKEND,
                ExecutionMode.CONSOLE, "orders", javascript.tasks(), List.of(), List.of(), null, null);

        assertThat(ComponentStarterTests.of(javascript).orElseThrow().file().path())
                .isEqualTo("tests/components/shop/tests/hidden/shop-starter.test.js");
        assertThat(ComponentStarterTests.of(typescript).orElseThrow().file().path())
                .isEqualTo("tests/components/shop/tests/hidden/shop-starter.test.ts");
        assertThat(ComponentStarterTests.of(unstacked)).isEmpty();
        assertThat(ComponentStarterTests.of(backend).orElseThrow().file().path())
                .isEqualTo("tests/components/orders/hidden/orders-starter.test.js");
    }
}
