package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.Chosen;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldProposal;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner.Stack;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.domain.V1Projection;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.ToolchainComponentLayouts;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/** The first composition of a new draft: it describes the project the template already holds, nothing more. */
class InitialCompositionPlannerTest {

    private static final Set<String> JAVA_ANGULAR_PATHS = Set.of("pom.xml", "src/main/java/App.java",
            "frontend/package.json", "frontend/src/main.ts");

    private final InitialCompositionPlanner planner = new InitialCompositionPlanner(new CompositionLimits(6));

    private static final Function<InitialCompositionPlanner.Part, Optional<Chosen>> ALL_AVAILABLE = part ->
            Optional.of(new Chosen("java".equals(part.technologyId()) ? "java" : "node", part.mode()));

    private static final ComponentLayouts LAYOUTS = (technologyId, function) ->
            "java".equals(technologyId) ? List.of("pom.xml") : List.of("package.json");

    private ScaffoldProposal plan(Stack stack, String composition, Set<String> paths) {
        return planner.plan(stack, 1, ALL_AVAILABLE, composition, paths, LAYOUTS);
    }

    private static CompositionDocument parse(ScaffoldProposal proposal) throws Exception {
        return CompositionParser.parsePublic(
                proposal.files().get(0).content().getBytes(StandardCharsets.UTF_8)).document();
    }

    @Test
    void aJavaAngularDraftGetsOneBackendAtTheRootAndTheFrontendUnderFrontend() throws Exception {
        ScaffoldProposal proposal = plan(new Stack(ProgrammingLanguage.JAVA, FrontendKind.ANGULAR, null), null,
                JAVA_ANGULAR_PATHS);

        assertThat(proposal.proposed()).isTrue();
        assertThat(proposal.files()).extracting(file -> file.path()).containsExactly(".tpi/composition.json");
        CompositionDocument document = parse(proposal);
        assertThat(document.components()).extracting(item -> item.id() + ":" + item.root())
                .containsExactly("api:.", "web:frontend");
        assertThat(document.components().get(1).mode()).isEqualTo(ExecutionMode.BROWSER_DEV_SERVER);
        V1Projection projection = V1Projection.of(document);
        assertThat(projection.compatible()).isTrue();
        assertThat(projection.language()).isEqualTo(ProgrammingLanguage.JAVA);
        assertThat(projection.frontendKind()).isEqualTo(FrontendKind.ANGULAR);
    }

    @Test
    void thePinnedAngularTemplateCanReceiveItsFirstComposition() {
        Set<String> templatePaths = Set.of("pom.xml", "src/main/java/ar/edu/utn/Main.java",
                "frontend/package.json", "frontend/src/app.component.ts", "frontend/package-lock.json",
                "frontend/angular.json", "frontend/tsconfig.json", "frontend/tsconfig.app.json",
                "frontend/proxy.conf.js", "frontend/src/main.ts");

        ScaffoldProposal proposal = planner.plan(new Stack(ProgrammingLanguage.JAVA, FrontendKind.ANGULAR, null), 1,
                ALL_AVAILABLE, null, templatePaths, new ToolchainComponentLayouts());

        assertThat(proposal.proposed()).isTrue();
        assertThat(proposal.diagnostics()).isEmpty();
        assertThat(proposal.files()).extracting(file -> file.path()).containsExactly(".tpi/composition.json");
    }

    @Test
    void thePinnedTypeScriptTemplateCanReceiveItsFirstComposition() {
        Set<String> templatePaths = Set.of("pom.xml", "src/main/java/ar/edu/utn/Main.java",
                "frontend/package.json", "frontend/package-lock.json", "frontend/index.html",
                "frontend/vite.config.ts", "frontend/src/main.ts", "frontend/tsconfig.json",
                "frontend/vitest.config.ts");

        ScaffoldProposal proposal = planner.plan(new Stack(ProgrammingLanguage.JAVA, FrontendKind.TYPESCRIPT, null),
                1, ALL_AVAILABLE, null, templatePaths, new ToolchainComponentLayouts());

        assertThat(proposal.proposed()).isTrue();
        assertThat(proposal.diagnostics()).isEmpty();
    }

    @Test
    void thePinnedJavaScriptTemplateCanReceiveItsFirstComposition() {
        Set<String> templatePaths = Set.of("pom.xml", "src/main/java/ar/edu/utn/Main.java",
                "frontend/package.json", "frontend/package-lock.json", "frontend/index.html",
                "frontend/vite.config.js", "frontend/src/index.js", "frontend/src/style.css",
                "frontend/vitest.config.js");

        ScaffoldProposal proposal = planner.plan(new Stack(ProgrammingLanguage.JAVA, FrontendKind.JAVASCRIPT, null),
                1, ALL_AVAILABLE, null, templatePaths, new ToolchainComponentLayouts());

        assertThat(proposal.proposed()).isTrue();
        assertThat(proposal.diagnostics()).isEmpty();
    }

    @Test
    void thePinnedStandaloneJavaScriptTemplateCanReceiveBothFunctions() {
        Set<String> templatePaths = Set.of("index.html", "package.json", "package-lock.json", "src/index.js",
                "src/style.css", "vite.config.js", "vitest.config.js");

        ScaffoldProposal frontend = planner.plan(new Stack(ProgrammingLanguage.JAVASCRIPT, FrontendKind.NONE,
                ExecutionFunction.FRONTEND), 1, ALL_AVAILABLE, null, templatePaths,
                new ToolchainComponentLayouts());
        ScaffoldProposal backend = planner.plan(new Stack(ProgrammingLanguage.JAVASCRIPT, FrontendKind.NONE,
                ExecutionFunction.BACKEND), 1, ALL_AVAILABLE, null, templatePaths,
                new ToolchainComponentLayouts());

        assertThat(frontend.proposed()).isTrue();
        assertThat(frontend.diagnostics()).isEmpty();
        assertThat(backend.proposed()).isTrue();
        assertThat(backend.diagnostics()).isEmpty();
    }

    @Test
    void aStandaloneJavaDraftIsASingleConsoleBackend() throws Exception {
        ScaffoldProposal proposal = plan(new Stack(ProgrammingLanguage.JAVA, FrontendKind.NONE, null), null,
                Set.of("pom.xml"));

        assertThat(proposal.proposed()).isTrue();
        CompositionDocument document = parse(proposal);
        assertThat(document.components()).hasSize(1);
        assertThat(document.components().get(0).mode()).isEqualTo(ExecutionMode.CONSOLE);
        assertThat(V1Projection.of(document).language()).isEqualTo(ProgrammingLanguage.JAVA);
    }

    @Test
    void aStandaloneJavaScriptFrontendKeepsItsDeclaredFunction() throws Exception {
        ScaffoldProposal proposal = plan(new Stack(ProgrammingLanguage.JAVASCRIPT, FrontendKind.NONE,
                ExecutionFunction.FRONTEND), null, Set.of("package.json"));

        assertThat(proposal.proposed()).isTrue();
        CompositionDocument document = parse(proposal);
        assertThat(document.components().get(0).function()).isEqualTo(ExecutionFunction.FRONTEND);
        assertThat(V1Projection.of(document).executionFunction()).isEqualTo(ExecutionFunction.FRONTEND);
    }

    @Test
    void anExistingCompositionIsNeverRewritten() {
        ScaffoldProposal proposal = plan(new Stack(ProgrammingLanguage.JAVA, FrontendKind.NONE, null), "{}",
                Set.of("pom.xml", ".tpi/composition.json"));

        assertThat(proposal.proposed()).isFalse();
        assertThat(proposal.diagnostics()).extracting(item -> item.code())
                .containsExactly("COMPOSITION_ALREADY_PRESENT");
        assertThat(proposal.files()).isEmpty();
    }

    @Test
    void aCompositionFilePresentWithoutTextIsStillNotOverwritten() {
        ScaffoldProposal proposal = plan(new Stack(ProgrammingLanguage.JAVA, FrontendKind.NONE, null), null,
                Set.of("pom.xml", ".tpi/composition.json"));

        assertThat(proposal.diagnostics()).extracting(item -> item.code())
                .containsExactly("COMPOSITION_ALREADY_PRESENT");
    }

    @Test
    void aStackVersion1CannotExpressIsRefusedNotInvented() {
        assertThat(plan(new Stack(ProgrammingLanguage.SQL, FrontendKind.NONE, null), null, Set.of()).diagnostics())
                .extracting(item -> item.code()).containsExactly("STACK_NOT_REPRESENTABLE");
        assertThat(plan(new Stack(ProgrammingLanguage.TYPESCRIPT, FrontendKind.NONE, null), null, Set.of())
                .diagnostics()).extracting(item -> item.code()).containsExactly("STACK_NOT_REPRESENTABLE");
    }

    @Test
    void anUnavailableCapabilityRefusesWithoutProposingAnything() {
        ScaffoldProposal proposal = planner.plan(new Stack(ProgrammingLanguage.JAVA, FrontendKind.ANGULAR, null), 1,
                part -> "angular".equals(part.technologyId()) ? Optional.empty() : ALL_AVAILABLE.apply(part), null,
                JAVA_ANGULAR_PATHS, LAYOUTS);

        assertThat(proposal.proposed()).isFalse();
        assertThat(proposal.diagnostics()).extracting(item -> item.code())
                .containsExactly("COMPONENT_CAPABILITY_UNAVAILABLE");
        assertThat(proposal.diagnostics().get(0).repairable()).isFalse();
    }

    @Test
    void aTemplateMissingItsRequiredFilesIsRefusedBecauseTheCompositionWouldLie() {
        ScaffoldProposal proposal = plan(new Stack(ProgrammingLanguage.JAVA, FrontendKind.ANGULAR, null), null,
                Set.of("pom.xml", "frontend/src/main.ts"));

        assertThat(proposal.proposed()).isFalse();
        assertThat(proposal.diagnostics()).extracting(item -> item.code())
                .containsExactly("TEMPLATE_LAYOUT_INCOMPLETE");
        assertThat(proposal.diagnostics().get(0).message()).contains("frontend/package.json");
    }

    @Test
    void theSameInputGivesTheSameBytes() {
        Stack stack = new Stack(ProgrammingLanguage.JAVA, FrontendKind.ANGULAR, null);

        assertThat(plan(stack, null, JAVA_ANGULAR_PATHS).files().get(0).content())
                .isEqualTo(plan(stack, null, JAVA_ANGULAR_PATHS).files().get(0).content());
    }
}
