package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.Chosen;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionCapabilityService;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionValidator;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.DetectedCompositionPlanner.Outcome;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.DetectedCompositionRequest.Choice;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.ComponentProjects;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.ComponentProjects.Project;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * The detection of projects and the manifest proposed from it: roles that are asked and not guessed, ids that do not
 * depend on the order, a proposal that always validates and never carries the private evaluation.
 */
class DetectedCompositionPlannerTest {

    private static final CompositionLimits LIMITS = new CompositionLimits(6);

    private final CompositionCapabilityService capabilities = new CompositionCapabilityService(
            definition -> Optional.empty(), LIMITS);

    private final DetectedCompositionPlanner planner = new DetectedCompositionPlanner(LIMITS);

    // ---- detection ---------------------------------------------------------------------------------------------

    @Test
    void anAngularWorkspaceIsOneProjectAndATypeScriptProjectNeedsNoAngularJson() {
        List<Project> projects = ComponentProjects.detect(List.of("web/package.json", "web/angular.json",
                "web/tsconfig.json", "lib/package.json", "lib/tsconfig.json", "script/package.json"));

        assertThat(projects).extracting(Project::root, Project::technologyId).containsExactly(
                org.assertj.core.api.Assertions.tuple("lib", "typescript"),
                org.assertj.core.api.Assertions.tuple("script", "javascript"),
                org.assertj.core.api.Assertions.tuple("web", "angular"));
    }

    @Test
    void generatedFoldersPrivateFoldersAndTestProjectsAreNotProjects() {
        List<Project> projects = ComponentProjects.detect(List.of("pom.xml", "target/pom.xml",
                "node_modules/x/package.json", "tests/hidden/pom.xml", ".tpi/composition.json",
                "src/App.Tests/App.Tests.csproj", "src/App/App.csproj"));

        assertThat(projects).extracting(Project::root, Project::technologyId).containsExactly(
                org.assertj.core.api.Assertions.tuple(".", "java"),
                org.assertj.core.api.Assertions.tuple("src/App", "csharp"));
    }

    @Test
    void aSolutionAtTheRootHoldsItsProjectsAndAMavenParentHoldsItsModules() {
        List<Project> projects = ComponentProjects.detect(List.of("pom.xml", "module/pom.xml", "App.sln",
                "src/App/App.csproj"));

        assertThat(projects).extracting(Project::root, Project::technologyId).containsExactly(
                org.assertj.core.api.Assertions.tuple(".", "csharp"),
                org.assertj.core.api.Assertions.tuple(".", "java"));
    }

    // ---- proposals ---------------------------------------------------------------------------------------------

    @Test
    void javaAndAngularAreProposedWithoutAnyQuestionAndTheProposalValidates() {
        Outcome outcome = plan(List.of("pom.xml", "web/package.json", "web/angular.json"), List.of());

        assertThat(outcome.status()).isEqualTo("PROPOSED");
        CompositionDocument document = parse(outcome);
        assertThat(document.components()).extracting(CompositionDocument.Component::id, c -> c.technologyId(),
                c -> c.root()).containsExactly(
                org.assertj.core.api.Assertions.tuple("api", "java", "."),
                org.assertj.core.api.Assertions.tuple("web", "angular", "web"));
        assertThat(CompositionValidator.validate(document, LIMITS)).isEmpty();
    }

    @Test
    void javaCSharpAndJavaScriptNeedTheRoleOfTheScriptAndThenValidate() {
        List<String> paths = List.of("api/pom.xml", "svc/Svc.csproj", "ui/package.json");

        Outcome asked = plan(paths, List.of());
        Outcome answered = plan(paths, List.of(new Choice("ui", "frontend", null)));

        assertThat(asked.status()).isEqualTo("NEEDS_CHOICES");
        assertThat(asked.files()).isEmpty();
        assertThat(asked.questions()).hasSize(1);
        assertThat(asked.questions().get(0).root()).isEqualTo("ui");
        assertThat(asked.questions().get(0).options()).containsExactly("BACKEND", "FRONTEND");
        assertThat(asked.questions().get(0).suggestedOption()).isEqualTo("FRONTEND");
        assertThat(answered.status()).isEqualTo("PROPOSED");
        assertThat(CompositionValidator.validate(parse(answered), LIMITS)).isEmpty();
        assertThat(parse(answered).components()).extracting(CompositionDocument.Component::root)
                .containsExactly("api", "svc", "ui");
    }

    @Test
    void aScriptAloneAsksTheRoleWithoutSuggestingOne() {
        Outcome outcome = plan(List.of("package.json"), List.of());

        assertThat(outcome.status()).isEqualTo("NEEDS_CHOICES");
        assertThat(outcome.questions().get(0).suggestedOption()).isNull();
    }

    @Test
    void aScriptNextToOneFixedProjectTakesTheRoleTheCombinationSuggests() {
        Outcome withBackend = plan(List.of("pom.xml", "ui/package.json"), List.of());
        Outcome withFrontend = plan(List.of("web/package.json", "web/angular.json", "svc/package.json"), List.of());

        assertThat(parse(withBackend).components()).extracting(c -> c.function().name())
                .containsExactly("BACKEND", "FRONTEND");
        assertThat(parse(withFrontend).components()).extracting(c -> c.function().name())
                .containsExactly("BACKEND", "FRONTEND");
    }

    @Test
    void theOrderOfThePathsAndOfTheChoicesDoesNotChangeTheProposal() {
        List<String> paths = new ArrayList<>(List.of("api/pom.xml", "svc/Svc.csproj", "ui/package.json",
                "ui2/package.json"));
        List<Choice> choices = new ArrayList<>(List.of(new Choice("ui", "FRONTEND", null),
                new Choice("ui2", "BACKEND", null)));
        Outcome first = plan(paths, choices);
        Collections.reverse(paths);
        Collections.reverse(choices);
        Outcome second = plan(paths, choices);

        assertThat(first.status()).isEqualTo("PROPOSED");
        assertThat(second.files()).isEqualTo(first.files());
        assertThat(plan(paths, choices).files()).isEqualTo(first.files());
    }

    @Test
    void idsComeFromTheFolderWithoutCollisionsOrReservedNames() {
        Outcome outcome = plan(List.of("a/api/pom.xml", "b/api/pom.xml", "db/pom.xml", "x/pom.xml", "My Service!/pom.xml"),
                List.of());

        assertThat(outcome.status()).isEqualTo("PROPOSED");
        assertThat(parse(outcome).components()).extracting(CompositionDocument.Component::id)
                .doesNotHaveDuplicates().allSatisfy(id -> assertThat(id).matches("[a-z][a-z0-9-]{1,30}[a-z0-9]"))
                .doesNotContain("db");
    }

    @Test
    void moreProjectsThanTheBudgetAreRefusedWithTheDiagnosticOfTheComposition() {
        List<String> paths = new ArrayList<>();
        for (int index = 0; index < 7; index++) {
            paths.add("svc" + index + "/pom.xml");
        }

        Outcome outcome = plan(paths, List.of());

        assertThat(outcome.status()).isEqualTo("REJECTED");
        assertThat(outcome.diagnostics()).extracting(diagnostic -> diagnostic.code())
                .contains("COMPOSITION_RESOURCE_BUDGET_EXCEEDED");
    }

    @Test
    void anHttpServiceIsOnlyProposedWhereTheDeploymentCanRunIt() {
        Outcome outcome = plan(List.of("pom.xml"), List.of(new Choice(".", "BACKEND", "HTTP_SERVICE")));

        assertThat(outcome.status()).isEqualTo("REJECTED");
        assertThat(outcome.diagnostics().get(0).code()).isEqualTo("COMPONENT_CAPABILITY_UNAVAILABLE");
    }

    @Test
    void anInvalidChoiceOrAnUnknownFolderIsRefusedAsRepairable() {
        assertThat(plan(List.of("pom.xml"), List.of(new Choice("nowhere", "BACKEND", null))).diagnostics().get(0)
                .code()).isEqualTo("CHOICE_UNKNOWN_ROOT");
        assertThat(plan(List.of("pom.xml"), List.of(new Choice(".", "FRONTEND", null))).diagnostics().get(0).code())
                .isEqualTo("CHOICE_INVALID");
        assertThat(plan(List.of("pom.xml"), List.of(new Choice(".", "BACKEND", "BROWSER_DEV_SERVER"))).diagnostics()
                .get(0).code()).isEqualTo("CHOICE_INVALID");
        assertThat(plan(List.of("README.md"), List.of()).diagnostics().get(0).code()).isEqualTo("NO_PROJECT_DETECTED");
    }

    @Test
    void oneFolderWithTwoProjectDescriptorsIsAmbiguous() {
        assertThat(plan(List.of("pom.xml", "package.json"), List.of()).diagnostics().get(0).code())
                .isEqualTo("ROOT_AMBIGUOUS");
    }

    @Test
    void theProposalNeverCarriesTheEvaluationNorAHiddenTest() {
        Outcome outcome = plan(List.of("pom.xml", "src/test/java/ar/edu/utn/visible/AppTest.java"), List.of());

        assertThat(outcome.files()).extracting(file -> file.path()).containsExactly(".tpi/composition.json");
        assertThat(outcome.files().get(0).content()).doesNotContain("hidden").doesNotContain("selected_components");
        assertThat(parse(outcome).components().get(0).tests()).extracting(test -> test.path())
                .containsExactly("src/test/java/ar/edu/utn/visible");
    }

    // ---- helpers -----------------------------------------------------------------------------------------------

    private Outcome plan(List<String> paths, List<Choice> choices) {
        return planner.plan(ComponentProjects.detect(paths), choices, 1, part -> capabilities.capabilities()
                .capabilities().stream().filter(item -> item.available()
                        && item.technologyId().equals(part.technologyId())
                        && item.function().equals(part.function().name()) && item.mode().equals(part.mode().name()))
                .findFirst().map(item -> new Chosen(item.runtimeRef(), part.mode())), paths);
    }

    private static CompositionDocument parse(Outcome outcome) {
        assertThat(outcome.files()).hasSize(1);
        return CompositionParser.parsePublic(outcome.files().get(0).content().getBytes(StandardCharsets.UTF_8))
                .document();
    }
}
